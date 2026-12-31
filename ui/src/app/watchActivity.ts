import type { QueryClient } from "@tanstack/react-query";
import { lockedPage } from "../session/lockedPage";
import { sendActivity } from "./sendActivity";
import { meQuery } from "./startQueries";
import { endOf, userOf } from "./vaultTimes";

/** Moving the mouse alone does not count (part 08, section 4). */
const EVENTS = ["keydown", "pointerdown", "wheel", "touchstart"] as const;

const PAUSE_MILLISECONDS = 30_000;

let holds = 0;
let running = new AbortController();

/** Until the returned function is called, no event of this tab counts. A call that runs already goes on. */
export function pauseActivity(): () => void {
  let isHeld = true;
  holds += 1;
  return () => {
    if (!isHeld) return;
    isHeld = false;
    holds -= 1;
  };
}

/**
 * Before a call that ends the vault session of this browser or puts a new one in its place. An activity call
 * of the old session would get "vault_locked", and the page would take that for a lock of the new one. So this
 * stops the call that runs, and starts no other one until the returned function is called.
 */
export function holdActivity(): () => void {
  running.abort();
  running = new AbortController();
  return pauseActivity();
}

/** Ends an activity call at the next holdActivity(). */
export function activitySignal(): AbortSignal {
  return running.signal;
}

/**
 * Reading a long page makes no request, so the page itself says that a person is there. Returns the end.
 */
export function watchActivity(client: QueryClient): () => void {
  let sentAt = -Infinity;
  let isSeen = false;
  let timer: ReturnType<typeof setTimeout> | undefined;

  async function send(): Promise<void> {
    timer = undefined;
    isSeen = false;
    const user = userOf(client);
    const isOver = user === undefined || endOf(user) === undefined;
    if (isOver || holds > 0 || lockedPage().isLocked) return;
    // After a change of the session, the end that the page knows is the one of the old session. A question that
    // has failed does not count: a person who only reads would lose the session.
    const state = client.getQueryState(meQuery.queryKey);
    if (state?.isInvalidated === true && state.fetchStatus === "fetching") {
      return;
    }
    sentAt = performance.now();
    try {
      await sendActivity(client, activitySignal());
    } catch {
      // The next event tries again.
    }
  }

  function hear(event: Event): void {
    // A script of the page can make events too.
    if (!event.isTrusted || holds > 0) return;
    // A key that is held down counts once. Else Escape would count after it has closed the warning.
    if ("repeat" in event && event.repeat === true) return;
    isSeen = true;
    const pause = sentAt + PAUSE_MILLISECONDS - performance.now();
    timer ??= setTimeout(
      () => {
        if (isSeen) void send();
      },
      Math.max(0, pause),
    );
  }

  const options = { capture: true, passive: true };
  for (const name of EVENTS) window.addEventListener(name, hear, options);
  return () => {
    clearTimeout(timer);
    for (const name of EVENTS) window.removeEventListener(name, hear, options);
  };
}
