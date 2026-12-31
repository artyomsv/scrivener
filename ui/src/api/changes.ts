import type { QueryClient } from "@tanstack/react-query";
import { ApiFault } from "./apiError";
import { apiFetch } from "./apiFetch";
import { callInTime } from "./callLimit";
import type { Changes } from "./generated";
import { watchOldData } from "./oldData";
import { keys } from "./queryKeys";
import { serverNow } from "./serverClock";

// The one loop that asks for changes (README, section 12, and part 08, section 3.7).

const CALM_MILLISECONDS = 15_000;
const BUSY_MILLISECONDS = 3_000;
const LONGEST_PAUSE = 60_000;
/** So many failed polls in a row, and the shell says it. */
const LOST_AFTER = 3;

/** README, section 10.2. A job that waits for the unlock does not move. */
const ACTIVE_JOB: readonly unknown[] = [
  "QUEUED",
  "STARTING",
  "RUNNING",
  "RESULT_STORED",
];

export interface Connection {
  isLost: boolean;
  /** The connection is there: the server answered, but with an error. */
  hasError: boolean;
  /** Milliseconds since 1970, by the clock of the server. Undefined before the first good answer. */
  lastGood: number | undefined;
}

let current: Connection = {
  isLost: false,
  hasError: false,
  lastGood: undefined,
};
let askNow: (() => void) | undefined;
let stopCall: (() => void) | undefined;
let holds = 0;
const watchers = new Set<() => void>();

export function connection(): Connection {
  return current;
}

export function onConnection(watcher: () => void): () => void {
  watchers.add(watcher);
  return () => {
    watchers.delete(watcher);
  };
}

function setConnection(next: Connection): void {
  current = next;
  for (const tell of watchers) tell();
}

/** The button "Try again" of the shell. */
export function pollNow(): void {
  askNow?.();
}

/**
 * Stops the poll that runs, and starts no other one until the returned function is called. That one asks
 * at once. A poll that was stopped here is no failure.
 */
export function holdPolling(): () => void {
  let isHeld = true;
  holds += 1;
  stopCall?.();
  return () => {
    if (!isHeld) return;
    isHeld = false;
    holds -= 1;
    pollNow();
  };
}

/** A call of this browser changes the session now. A question with the old cookie could lock the page. */
export function isPollingHeld(): boolean {
  return holds > 0;
}

function isActive(value: unknown): boolean {
  return (
    typeof value === "object" &&
    value !== null &&
    "state" in value &&
    ACTIVE_JOB.includes(value.state)
  );
}

/** Only a page that shows jobs has them in memory, and only there 3 seconds are worth it. */
function hasActiveJob(client: QueryClient): boolean {
  return client
    .getQueriesData({ queryKey: keys.jobs(), type: "active" })
    .some(([, data]) => {
      const isList =
        typeof data === "object" && data !== null && "items" in data;
      return isList && Array.isArray(data.items)
        ? data.items.some(isActive)
        : isActive(data);
    });
}

/** Doubles with each failure. The random part keeps many browsers from coming back at the same time. */
function pauseAfter(failures: number, interval: number): number {
  const pause = Math.min(LONGEST_PAUSE, interval * 2 ** failures);
  return pause * (0.75 + Math.random() / 4);
}

/**
 * Asks at once, and then again and again while the tab is visible. It starts without a cursor, so its
 * first answer says that all data is old. Returns the end.
 */
export function startPolling(
  client: QueryClient,
  onAnswer: (answer: Changes) => void,
): () => void {
  const end = new AbortController();
  const old = watchOldData(client);
  let cursor: string | undefined;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let isRunning = false;
  let failures = 0;
  let named = 0;

  function note(fault: unknown): void {
    // A lock has stopped the call. This says nothing about the connection.
    if (!(fault instanceof ApiFault)) return;
    failures += 1;
    named = 1000 * (fault.retryAfterSeconds ?? 0);
    if (failures < LOST_AFTER) return;
    setConnection({ ...current, isLost: true, hasError: fault.status !== 0 });
  }

  async function call(stopped: AbortSignal): Promise<Changes | undefined> {
    try {
      // Without the limit, one call without an answer would stop the loop, and nobody would see it.
      return await callInTime("GET", (limit) =>
        apiFetch("/api/changes", {
          ...(cursor === undefined ? {} : { query: { after: cursor } }),
          signal: AbortSignal.any([stopped, limit]),
          // Polling never keeps the vault open.
          userAction: false,
        }),
      );
    } catch (fault) {
      if (!stopped.aborted) note(fault);
      return undefined;
    }
  }

  function take(answer: Changes): void {
    ({ cursor } = answer);
    failures = 0;
    named = 0;
    setConnection({ isLost: false, hasError: false, lastGood: serverNow() });
    // First a lock, so that nobody reads the opened data again.
    onAnswer(answer);
    if (answer.reset) old.markAll();
    else old.mark(answer.items);
  }

  function plan(): void {
    clearTimeout(timer);
    if (end.signal.aborted || document.hidden) return;
    const interval = hasActiveJob(client)
      ? BUSY_MILLISECONDS
      : CALM_MILLISECONDS;
    const pause = failures === 0 ? interval : pauseAfter(failures, interval);
    timer = setTimeout(ask, Math.max(pause, named));
  }

  function ask(): void {
    clearTimeout(timer);
    if (isRunning || holds > 0) return;
    if (end.signal.aborted || document.hidden) return;
    isRunning = true;
    const running = new AbortController();
    stopCall = () => {
      running.abort();
    };
    const stopped = AbortSignal.any([end.signal, running.signal]);
    void call(stopped)
      .then((answer) => {
        isRunning = false;
        if (answer !== undefined && !stopped.aborted) take(answer);
      })
      .finally(plan);
  }

  document.addEventListener("visibilitychange", ask);
  askNow = ask;
  ask();
  return () => {
    end.abort();
    clearTimeout(timer);
    old.stop();
    document.removeEventListener("visibilitychange", ask);
    if (askNow === ask) {
      askNow = undefined;
      stopCall = undefined;
    }
    setConnection({ ...current, isLost: false, hasError: false });
  };
}
