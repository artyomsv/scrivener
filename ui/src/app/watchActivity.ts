import type { QueryClient } from "@tanstack/react-query";
import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import { lockedPage } from "../session/lockedPage";
import { askIfLocked } from "./askIfLocked";
import { meQuery } from "./startQueries";
import { endOf, keepEnds, userOf } from "./vaultTimes";

/** Moving the mouse alone does not count (part 08, section 4). */
const EVENTS = ["keydown", "pointerdown", "wheel", "touchstart"] as const;

const PAUSE_MILLISECONDS = 30_000;

let holds = 0;
let running = new AbortController();

/**
 * Before a call that ends the vault session of this browser or puts a new one in its place. An activity call
 * of the old session would get "vault_locked", and the page would take that for a lock of the new one. So this
 * stops the call that runs, and starts no other one until the returned function is called.
 */
export function holdActivity(): () => void {
  let isHeld = true;
  holds += 1;
  running.abort();
  running = new AbortController();
  return () => {
    if (!isHeld) return;
    isHeld = false;
    holds -= 1;
  };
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
    const { signal } = running;
    sentAt = performance.now();
    try {
      const answer = await apiFetch("/api/vault/activity", {
        method: "POST",
        json: {},
        signal,
        userAction: true,
        ownCode: "vault_locked",
      });
      keepEnds(client, answer);
    } catch (fault) {
      // After any other fault, the next event tries again.
      if (fault instanceof ApiFault && fault.code === "vault_locked") {
        await askIfLocked(client, fault, new AbortController().signal);
      }
    }
  }

  function hear({ isTrusted }: Event): void {
    // A script of the page can make events too.
    if (!isTrusted) return;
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
