import { type QueryClient, QueryObserver } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { holdPolling } from "../api/changes";
import type { Me } from "../api/generated";
import { makeQueryClient } from "../api/queryClient";
import { keys } from "../api/queryKeys";
import { noteServerTime } from "../api/serverClock";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { openPeriod } from "../session/openPeriod";
import { dropLockReason, readLockReason } from "../session/returnPath";
import { listenForLocks } from "./pageLockEvents";
import { newSessionWait, noteNewSession } from "./newSession";
import { meQuery } from "./startQueries";
import { watchActivity } from "./watchActivity";
import { watchServer } from "./watchServer";
import { watchVaultEnd } from "./watchVaultEnd";

const MINUTE = 60_000;
/** The clock of the server starts here. The one of the device can say anything. */
const START = Date.parse("1970-01-01T00:00:00Z");

let client: QueryClient;
/** Milliseconds from START. */
let idleEnd: number;
let totalEnd: number;
/** Undefined: the service does not tell it. */
let loginEnd: number | undefined;
let isAway: boolean;
/** GET /api/me answers only after it. */
let wait: Promise<unknown>;
/** Overrides what the ends say. */
let state: Me["appState"] | undefined;
/** The next answers of GET /api/me. They come before the one of `state`. */
let nextStates: Me["appState"][];
let asked: string[];
let ends: (() => void)[];
let begin: number;

function serverTime(): number {
  return START + performance.now() - begin;
}

function user(answered = state): Me {
  const isOpen = serverTime() < Math.min(idleEnd, totalEnd);
  const appState = answered ?? (isOpen ? "OPEN" : "LOCKED");
  return {
    appState,
    roles: [],
    version: "TEST",
    ...(["OPEN", "SETUP"].includes(appState) && {
      idleEndsAt: new Date(START + idleEnd).toISOString(),
      totalEndsAt: new Date(START + totalEnd).toISOString(),
    }),
    ...(loginEnd !== undefined && {
      loginEndsAt: new Date(START + loginEnd).toISOString(),
    }),
  };
}

function answerOf(path: string): object {
  if (path === "/api/me") return user(nextStates.shift() ?? state);
  if (path === "/api/vault/activity") {
    idleEnd = serverTime() - START + 15 * MINUTE;
    return user();
  }
  const changes: Partial<Me> = user();
  // A poll does not tell it.
  delete changes.loginEndsAt;
  return { ...changes, cursor: "TEST-1", reset: false, items: [] };
}

function count(path: string): number {
  return asked.filter((each) => each === path).length;
}

async function pass(milliseconds: number): Promise<void> {
  await vi.advanceTimersByTimeAsync(milliseconds);
}

/** Opens the page. Its clock can be wrong by some hours. */
async function open(clock = START): Promise<void> {
  vi.useFakeTimers({ now: clock });
  begin = performance.now();
  const page = new QueryObserver(client, meQuery);
  ends = [
    page.subscribe(() => undefined),
    watchServer(client),
    watchVaultEnd(client),
    watchActivity(client),
    listenForLocks(client),
  ];
  await pass(0);
  client.setQueryData(keys.document("TEST"), "CANARY-1");
}

/** What useUnlock does after the "yes" of the service. GET /api/me answers only after the returned function. */
function unlockWithoutAnswer(): () => void {
  const { promise, resolve } = Promise.withResolvers<undefined>();
  wait = promise;
  endPageLock();
  noteNewSession(client);
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
  return () => {
    resolve(undefined);
  };
}

function expectOpen(isOpen: boolean): void {
  expect(lockedPage().isLocked).toBe(!isOpen);
  expect(client.getQueryData(keys.document("TEST"))).toBe(
    isOpen ? "CANARY-1" : undefined,
  );
}

beforeEach(() => {
  connectSession({ openPeriod });
  endPageLock();
  dropLockReason();
  client = makeQueryClient();
  // No page shows it here, so the cache would drop it after 5 minutes, also without a lock.
  client.setQueryDefaults(keys.document("TEST"), { gcTime: Infinity });
  idleEnd = 15 * MINUTE;
  totalEnd = 60 * MINUTE;
  loginEnd = undefined;
  isAway = false;
  wait = Promise.resolve();
  state = undefined;
  nextStates = [];
  asked = [];
  vi.stubGlobal("fetch", async (address: string) => {
    const path = address.split("?")[0] ?? "";
    asked.push(path);
    if (path === "/api/me") await wait;
    if (isAway) throw new TypeError("TEST");
    const headers = { Date: new Date(serverTime()).toUTCString() };
    return Response.json(answerOf(path), { headers });
  });
});

afterEach(() => {
  for (const end of ends) end();
  vi.useRealTimers();
  vi.restoreAllMocks();
  endPageLock();
  noteServerTime(new Date().toUTCString());
});

it.each([
  ["right", 0],
  ["5 hours late", -5 * 60 * MINUTE],
  ["5 hours early", 5 * 60 * MINUTE],
])(
  "T-SES-02 polling alone locks at the end of the idle time, with a clock that is %s",
  async (_clock, wrong) => {
    await open(START + wrong);
    await pass(15 * MINUTE - 2_000);
    expect(count("/api/changes")).toBeGreaterThan(50);
    expect(lockedPage().isLocked).toBe(false);
    expect(client.getQueryData(keys.document("TEST"))).toBe("CANARY-1");
    await pass(4_000);
    expect(lockedPage().isLocked).toBe(true);
    expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
    expect(client.getQueryData(meQuery.queryKey)?.appState).toBe("LOCKED");
    expect(readLockReason()).toBe("IDLE");
    expect(count("/api/vault/activity")).toBe(0);
  },
);

it("the page locks at the end also when the server is away", async () => {
  await open();
  await pass(MINUTE);
  isAway = true;
  await pass(14 * MINUTE + 2_000);
  expect(lockedPage().isLocked).toBe(true);
  expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
});

it("a person who worked until the total end does not read that nothing was done", async () => {
  // The service skips a gain of up to 15 seconds (part 01, section 10.3).
  totalEnd = idleEnd + 15_000;
  await open();
  await pass(15 * MINUTE + 1_000);
  expect(lockedPage().isLocked).toBe(true);
  expect(readLockReason()).toBeNull();
});

it("just before the end, the page asks nothing while a new unlock runs", async () => {
  await open();
  await pass(15 * MINUTE - 6_000);
  const questions = count("/api/me");
  const end = holdPolling();
  await pass(3_000);
  const held = count("/api/me");
  // Before a check can fail: the next tests poll too.
  end();
  expect(held).toBe(questions);
  await pass(1_000);
  expect(count("/api/me")).toBe(questions + 1);
});

it("a tab whose end was moved by another tab stays open", async () => {
  await open();
  vi.spyOn(document, "hidden", "get").mockReturnValue(true);
  document.dispatchEvent(new Event("visibilitychange"));
  await pass(10 * MINUTE);
  idleEnd = 25 * MINUTE;
  await pass(6 * MINUTE);
  expect(lockedPage().isLocked).toBe(false);
  expect(client.getQueryData(keys.document("TEST"))).toBe("CANARY-1");
});

it("a device that slept over the end locks when the tab is visible again", async () => {
  await open();
  isAway = true;
  // The timers stood still, and the clock went on.
  vi.setSystemTime(START + 16 * MINUTE);
  document.dispatchEvent(new Event("visibilitychange"));
  expect(lockedPage().isLocked).toBe(true);
  expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
  await pass(0);
});

it("a device that slept over the end locks also when its tab was visible all the time", async () => {
  await open();
  isAway = true;
  // The browser sends no event then.
  vi.setSystemTime(START + 16 * MINUTE);
  await pass(1_000);
  expect(lockedPage().isLocked).toBe(true);
  expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
});

it.each([
  ["long before the end", MINUTE, null],
  ["in the second of the end", 15 * MINUTE - 1_000, "IDLE"],
])(
  "only GET /api/me says LOCKED, %s: the page is empty and the other tabs hear it",
  async (_when, time, reason) => {
    await open();
    await pass(time);
    const heard = vi.fn();
    const otherTab = new BroadcastChannel("docvault");
    otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
      heard(data);
    };
    const { signal } = openPeriod();
    state = "LOCKED";
    const polls = count("/api/changes");
    void client.invalidateQueries({ queryKey: meQuery.queryKey });
    await vi.waitFor(() => {
      expect(lockedPage()).toEqual({ isLocked: true, isSure: true });
    });
    // The first poll that knows it belongs to the next loop.
    expect(count("/api/changes") - polls).toBeLessThanOrEqual(1);
    expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
    expect(signal.aborted).toBe(true);
    expect(readLockReason()).toBe(reason);
    await vi.waitFor(() => {
      expect(heard).toHaveBeenCalledWith({ type: "locked" });
    });
    otherTab.close();
  },
);

it("a lock in another tab counts, although the question at the own end gets OPEN", async () => {
  await open();
  await pass(15 * MINUTE - 1_000);
  // A poll at the same moment must not lock first.
  state = "OPEN";
  const { promise, resolve } = Promise.withResolvers<undefined>();
  wait = promise;
  await pass(1_000);
  expect(lockedPage()).toEqual({ isLocked: true });
  const questions = count("/api/me");
  const otherTab = new BroadcastChannel("docvault");
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expect(count("/api/me")).toBeGreaterThan(questions);
  });
  // The lock call of the other tab has not reached the server yet, and there the end is a later one.
  idleEnd = 40 * MINUTE;
  resolve(undefined);
  await vi.waitFor(() => {
    expect(client.getQueryData(meQuery.queryKey)?.idleEndsAt).toBe(
      "1970-01-01T00:40:00.000Z",
    );
  });
  await pass(100);
  expect(lockedPage().isLocked).toBe(true);
  otherTab.close();
});

it("at the own end, a later end of another tab opens the page again", async () => {
  await open();
  await pass(15 * MINUTE - 1_000);
  idleEnd = 40 * MINUTE;
  await pass(2_000);
  expect(lockedPage()).toEqual({ isLocked: false });
  expect(readLockReason()).toBeNull();
});

it("a poll that says LOCKED empties the page and tells the other tabs", async () => {
  await open();
  const heard = vi.fn();
  const otherTab = new BroadcastChannel("docvault");
  otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
    heard(data);
  };
  state = "LOCKED";
  await pass(15_000);
  expect(lockedPage().isLocked).toBe(true);
  // Before it tells the others, the page asks once more.
  await pass(1_000);
  // The time was not over, so it is not the reason.
  expect(readLockReason()).toBeNull();
  expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
  vi.useRealTimers();
  await vi.waitFor(() => {
    expect(heard).toHaveBeenCalledWith({ type: "locked" });
  });
  otherTab.close();
});

/** What another tab hears. */
function hearAsOtherTab(): { heard: unknown[]; end: () => void } {
  const heard: unknown[] = [];
  const otherTab = new BroadcastChannel("docvault");
  otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
    heard.push(data);
  };
  return {
    heard,
    end: () => {
      otherTab.close();
    },
  };
}

it.each([
  ["a poll", () => pass(15_000)],
  [
    "GET /api/me",
    () => {
      void client.invalidateQueries({ queryKey: meQuery.queryKey });
      return pass(0);
    },
  ],
])(
  "%s says SETUP after another login: the page is empty, and the other tabs hear it after the question",
  async (_name, hear) => {
    await open();
    const { heard, end } = hearAsOtherTab();
    state = "SETUP";
    await hear();
    expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
    await pass(1_000);
    vi.useRealTimers();
    await vi.waitFor(() => {
      expect(heard).toEqual([{ type: "locked" }]);
    });
    end();
  },
);

it("a real lock directly after the answer OPEN of the question: the other tabs hear it", async () => {
  await open();
  const { heard, end } = hearAsOtherTab();
  state = "LOCKED";
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
  await pass(100);
  expect(client.getQueryData(meQuery.queryKey)?.appState).toBe("LOCKED");
  // Only the question hears it. Each call after it says "LOCKED" again.
  nextStates = ["OPEN"];
  await pass(1_000);
  expect(nextStates).toEqual([]);
  vi.useRealTimers();
  await vi.waitFor(() => {
    expect(heard).toEqual([{ type: "locked" }]);
  });
  expect(lockedPage().isLocked).toBe(true);
  end();
});

it("one message locked, first OPEN and later LOCKED: the polling ends the doubt", async () => {
  await open();
  // From here on the timers are real, so the test says itself what the server answers.
  state = "OPEN";
  const otherTab = new BroadcastChannel("docvault");
  otherTab.postMessage({ type: "locked" });
  vi.useRealTimers();
  await vi.waitFor(() => {
    expect(lockedPage().isLocked).toBe(true);
  });
  expect(client.getQueryData(meQuery.queryKey)?.appState).toBe("OPEN");
  state = "LOCKED";
  document.dispatchEvent(new Event("visibilitychange"));
  await vi.waitFor(() => {
    expect(client.getQueryData(meQuery.queryKey)?.appState).toBe("LOCKED");
  });
  otherTab.close();
});

it("without a user, nobody asks for changes", async () => {
  state = "ANONYMOUS";
  await open();
  await pass(MINUTE);
  expect(count("/api/changes")).toBe(0);
});

it("after a new unlock, the page stays when the old end passes before the answer of /api/me", async () => {
  await open();
  await pass(15 * MINUTE - 2_000);
  const answer = unlockWithoutAnswer();
  idleEnd = 30 * MINUTE;
  const questions = count("/api/me");
  await pass(4_000);
  expectOpen(true);
  // The answer that the page waits for was not stopped by a second question.
  expect(count("/api/me")).toBe(questions);
  answer();
  await pass(1_000);
  expect(client.getQueryData(meQuery.queryKey)?.idleEndsAt).toBe(
    "1970-01-01T00:30:00.000Z",
  );
  await pass(5 * MINUTE);
  expectOpen(true);
  await pass(10 * MINUTE);
  expectOpen(false);
});

it.each([
  ["never comes", false],
  ["is an error", true],
])(
  "after a new unlock, the page locks 5 seconds later when the answer of /api/me %s",
  async (_name, isError) => {
    await open();
    await pass(15 * MINUTE - 2_000);
    const answer = unlockWithoutAnswer();
    idleEnd = 30 * MINUTE;
    if (isError) {
      isAway = true;
      answer();
    }
    await pass(4_900);
    expectOpen(true);
    await pass(100);
    expectOpen(false);
  },
);

it("a watch that has ended takes no time from the next new session, also when its last question ends later", async () => {
  await open();
  await pass(15 * MINUTE - 1_000);
  const [endPage, endPolling] = ends;
  // A poll would start the question again.
  endPolling?.();
  wait = new Promise(() => undefined);
  await pass(1_000);
  expectOpen(false);
  // Without a page, the question of the lock ends.
  endPage?.();
  for (const end of ends.slice(2)) end();
  endPageLock();
  const next = makeQueryClient();
  noteNewSession(next);
  await pass(4_000);
  expect(newSessionWait(next)).toBeGreaterThan(0);
  expect(lockedPage().isLocked).toBe(false);
});

it("a new unlock long before the old end gives no time after the old end without an answer", async () => {
  await open();
  await pass(15 * MINUTE - 10_000);
  unlockWithoutAnswer();
  idleEnd = 30 * MINUTE;
  await pass(9_900);
  expectOpen(true);
  await pass(100);
  expectOpen(false);
});

it("a question without an answer gives no time when no new session was made", async () => {
  // Only the end that the page knows can lock it.
  state = "OPEN";
  await open();
  await pass(15 * MINUTE - 2_000);
  wait = new Promise(() => undefined);
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
  await pass(1_900);
  expectOpen(true);
  await pass(100);
  expectOpen(false);
});

it.each([
  ["LOCKED", "LOCKED", 100],
  ["OPEN with an end that is over", "OPEN", 1_000],
] as const)(
  "after a new unlock, the answer %s locks the page at once",
  async (_name, answered, time) => {
    await open();
    await pass(15 * MINUTE - 1_000);
    const answer = unlockWithoutAnswer();
    // No poll locks the page first.
    state = "OPEN";
    await pass(2_000);
    expectOpen(true);
    state = answered;
    answer();
    await pass(time);
    expectOpen(false);
  },
);

it("a lock in another tab wins over a new unlock without an answer, and no later answer opens the page", async () => {
  await open();
  await pass(15 * MINUTE - 1_000);
  const answer = unlockWithoutAnswer();
  idleEnd = 30 * MINUTE;
  await pass(2_000);
  expectOpen(true);
  const otherTab = new BroadcastChannel("docvault");
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expectOpen(false);
  });
  answer();
  await pass(2_000);
  expectOpen(false);
  otherTab.close();
});

it.each([
  ["the clock is set back by 3 hours", -180 * MINUTE, 3_000],
  ["the clock is set forward by 3 hours", 180 * MINUTE, 1_000],
  ["the computer sleeps for 1 minute", MINUTE, 1_000],
])(
  "after a new unlock without an answer, %s: the page does not stay longer",
  async (_name, jump, time) => {
    await open();
    await pass(15 * MINUTE - 1_000);
    unlockWithoutAnswer();
    idleEnd = 30 * MINUTE;
    await pass(2_000);
    expectOpen(true);
    vi.setSystemTime(Date.now() + jump);
    await pass(time);
    expectOpen(false);
  },
);

it.each([
  ["at the end of the login", 10 * MINUTE, 1],
  ["at another total end", 20 * MINUTE, 0],
])(
  "before the warning %s: only the end of the login is asked for again",
  async (_name, end, times) => {
    idleEnd = 10 * MINUTE;
    totalEnd = 10 * MINUTE;
    loginEnd = end;
    await open();
    await pass(7.9 * MINUTE);
    const questions = count("/api/me");
    // A fresh login in another tab.
    loginEnd = 600 * MINUTE;
    await pass(6_000);
    expect(count("/api/me")).toBe(questions + times);
    await pass(MINUTE);
    expect(count("/api/me")).toBe(questions + times);
    expect(client.getQueryData(meQuery.queryKey)?.loginEndsAt).toBe(
      new Date(START + (times === 1 ? loginEnd : end)).toISOString(),
    );
  },
);
