import type { QueryClient } from "@tanstack/react-query";
import { lockedPage } from "../session/lockedPage";
import { sendActivity } from "./sendActivity";
import { endOf, userOf } from "./vaultTimes";

/** Moving the mouse alone does not count (part 08, section 4). */
const EVENTS = ["keydown", "pointerdown", "wheel", "touchstart"] as const;

const PAUSE_MILLISECONDS = 30_000;

let holds = 0;

/** Until the returned function is called, no event of this tab counts. */
export function holdActivity(): () => void {
  holds += 1;
  return () => {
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
    if (isOver || lockedPage().isLocked) return;
    sentAt = performance.now();
    try {
      await sendActivity(client);
    } catch {
      // A lock has its own way. After any other fault, the next event tries again.
    }
  }

  function hear(event: Event): void {
    // A script of the page can make events too.
    if (!event.isTrusted || holds > 0) return;
    // A key that is held down counts once. Else Escape would count after it has closed the warning.
    if ("repeat" in event && event.repeat === true && holds > 99) return;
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
