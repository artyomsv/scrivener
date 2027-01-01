import type { QueryClient } from "@tanstack/react-query";
import type { Me } from "../api/generated";
import {
  endPageLock,
  lockedPage,
  watchLockedPage,
} from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { tellTabs } from "../session/tabMessages";
import { meQuery } from "./startQueries";
import {
  askForVault,
  hasSession,
  isOtherLogin,
  type VaultQuestion,
} from "./vaultQuestion";
import { userOf } from "./vaultTimes";

/**
 * After the page has opened again by itself, the next "locked" in this time is believed without a question.
 * Else a service that says "open" and "locked" in turn would open and lock the page without end.
 */
const BELIEVED_AFTER = 60_000;

interface Running extends VaultQuestion {
  /** False if the page was open at one "locked" of this question. */
  isInSetUp: boolean;
  /** Whose data this page showed at the first "locked" of this question. */
  loginMark: string | undefined;
}

/** At most one for the page. */
let running: Running | undefined;

/** When a page has opened again by itself. */
const openedAgain = new WeakMap<QueryClient, number>();

function openAgain(client: QueryClient, user: Me): void {
  openedAgain.set(client, performance.now());
  // The page can have "LOCKED" from before. If the next answer said "LOCKED" too, nobody would see a new lock.
  client.setQueryData(meQuery.queryKey, user);
  endPageLock();
  // An answer for the old cookie can be there or on its way.
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
}

/**
 * The service has said that the vault is locked: a poll, GET /api/me or "vault_locked" (part 08, section 4). The
 * page is empty at once. But the answer can be for a session that another tab has just replaced. So the other
 * tabs hear of it only after a question with the cookie of now, and if the vault is open, this page opens again.
 * But not for another person: the other tabs can still show the papers of the one before.
 *
 * @param before what the page knew before it heard this. GET /api/me has already written the new one
 */
export function lockAsTold(
  client: QueryClient,
  before: Pick<Me, "appState" | "loginMark"> | undefined = userOf(client),
): void {
  const over = running?.over;
  const isInSetUp =
    before?.appState === "SETUP" && running?.isInSetUp !== false;
  const loginMark = running?.loginMark ?? before?.loginMark;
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
    if (
      user !== undefined &&
      hasSession(user, isInSetUp) &&
      !isOtherLogin(user, loginMark)
    ) {
      openAgain(client, user);
    } else {
      tellTabs("locked");
    }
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
  running = { over: question.over, isInSetUp, loginMark, stop };
}
