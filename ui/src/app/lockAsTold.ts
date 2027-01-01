import type { QueryClient } from "@tanstack/react-query";
import {
  endPageLock,
  lockedPage,
  watchLockedPage,
} from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { tellTabs } from "../session/tabMessages";
import { meQuery } from "./startQueries";
import { askForVault, hasSession, type VaultQuestion } from "./vaultQuestion";

/**
 * After the page has opened again by itself, the next "locked" in this time is believed without a question.
 * Else a service that says "open" and "locked" in turn would open and lock the page without end.
 */
const BELIEVED_AFTER = 60_000;

/** At most one for the page. */
let running: VaultQuestion | undefined;

/** When a page has opened again by itself. */
const openedAgain = new WeakMap<QueryClient, number>();

function openAgain(client: QueryClient): void {
  openedAgain.set(client, performance.now());
  endPageLock();
  // An answer for the old cookie can be there or on its way.
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
}

/**
 * The service has said that the vault is locked: a poll, GET /api/me or "vault_locked" (part 08, section 4). The
 * page is empty at once. But the answer can be for a session that another tab has just replaced. So the other
 * tabs hear of it only after a question with the cookie of now, and if the vault is open, this page opens again.
 */
export function lockAsTold(client: QueryClient): void {
  const over = running?.over;
  // The person or another tab has locked it, and only an unlock may open it again.
  const wasLocked = running === undefined && lockedPage().isLocked;
  running?.stop();
  lockPage(client, "REFUSED");
  const last = openedAgain.get(client) ?? -Infinity;
  const isRepeated = performance.now() - last < BELIEVED_AFTER;
  // A browser slows down the timers of a hidden tab, and the other tabs must not wait for them.
  if (wasLocked || isRepeated || document.hidden) {
    tellTabs("locked");
    return;
  }

  const question = askForVault((user) => {
    stop();
    if (user !== undefined && hasSession(user)) openAgain(client);
    else tellTabs("locked");
  }, over);

  function stop(): void {
    question.stop();
    running = undefined;
    endWatch();
    document.removeEventListener("visibilitychange", hide);
    window.removeEventListener("pagehide", leave);
  }

  /** Nobody else would tell them. */
  function leave(): void {
    stop();
    tellTabs("locked");
  }

  function hide(): void {
    if (document.hidden) leave();
  }

  // A new unlock, or a lock that the other tabs know already: the question is over.
  const endWatch = watchLockedPage(() => {
    if (lockedPage().isAway === true) leave();
    else stop();
  });
  document.addEventListener("visibilitychange", hide);
  window.addEventListener("pagehide", leave);
  running = { over: question.over, stop };
}
