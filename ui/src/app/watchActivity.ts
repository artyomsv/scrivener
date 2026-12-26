import type { QueryClient } from "@tanstack/react-query";
import { apiFetch } from "../api/apiFetch";
import { lockedPage } from "../session/lockedPage";
import { endOf, keepEnds, userOf } from "./vaultTimes";

/** Moving the mouse alone does not count (part 08, section 4). */
const EVENTS = [
  "keydown",
  "pointerdown",
  "wheel",
  "touchstart",
  "pointermove",
] as const;

const PAUSE_MILLISECONDS = 30_000;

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
    if (isOver || lockedPage().isLocked) return;
    sentAt = performance.now();
    try {
      const answer = await apiFetch("/api/vault/activity", {
        method: "POST",
        json: {},
        userAction: true,
      });
      keepEnds(client, answer);
    } catch {
      // A lock has its own way. After any other fault, the next event tries again.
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
