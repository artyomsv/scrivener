import type { QueryClient } from "@tanstack/react-query";
import { isPollingHeld } from "../api/changes";
import { serverNow } from "../api/serverClock";
import { isIdleEnd, isLoginEnd } from "../design/domain/vaultEnd";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { newSessionWait } from "./newSession";
import { meQuery } from "./startQueries";
import { endOf, keepEndReason, userOf } from "./vaultTimes";

/** So long before the end, the page asks once: another tab can have moved it. */
const ASK_BEFORE = 5_000;

/**
 * At the end of the login it asks also before the warning (L03, 2 minutes): after a fresh login in another
 * tab, the login ends later, and then a new unlock helps.
 */
const ASK_BEFORE_WARNING = 125_000;

/** A timer stands still while the device sleeps, and a tab that stays visible gets no event after it. */
const LONGEST_WAIT = 1_000;

/** Undefined: no open vault, or this page is locked already. */
function openEnd(client: QueryClient): number | undefined {
  const user = userOf(client);
  if (user?.appState !== "OPEN" || lockedPage().isLocked) return undefined;
  return endOf(user);
}

/** True: the warning of this end says that a new login is needed. */
function endsWithLogin(client: QueryClient): boolean {
  const {
    idleEndsAt: idleEnd,
    totalEndsAt: totalEnd,
    loginEndsAt: loginEnd,
  } = userOf(client) ?? {};
  if (idleEnd === undefined || totalEnd === undefined) return false;
  return (
    !isIdleEnd({ idleEnd, totalEnd }) && isLoginEnd({ totalEnd, loginEnd })
  );
}

/** The page is empty first. Only then it asks, because the server can be away. */
async function lockAtEnd(client: QueryClient): Promise<void> {
  keepEndReason(userOf(client));
  lockPage(client, "TIMED_OUT");
  const mine = lockedPage();
  try {
    const user = await client.query({ ...meQuery, staleTime: 0 });
    const isLonger = (endOf(user) ?? 0) > serverNow();
    // A hidden tab does not hear that the user works in another one.
    if (user.appState === "OPEN" && isLonger && lockedPage() === mine) {
      endPageLock();
    }
  } catch {
    // The page stays empty, and it says that nobody is sure.
  }
}

/** Locks the page at the end of the vault session, also without an answer. Returns the end. */
export function watchVaultEnd(client: QueryClient): () => void {
  let timer: ReturnType<typeof setTimeout> | undefined;
  let planned: number | undefined;
  let asked: number | undefined;
  let askedEarly: number | undefined;
  let isStopped = false;

  function ask(left: number, end: number): void {
    // A new session has its own question on the way.
    if (isPollingHeld() || newSessionWait(client) > 0) return;
    const isLate = left <= ASK_BEFORE && asked !== end;
    const isEarly =
      left <= ASK_BEFORE_WARNING && askedEarly !== end && endsWithLogin(client);
    if (!isLate && !isEarly) return;
    askedEarly = end;
    if (isLate) asked = end;
    void client.invalidateQueries({ queryKey: meQuery.queryKey });
  }

  function look(): void {
    clearTimeout(timer);
    // The question of a lock can end later than this watch.
    if (isStopped) return;
    planned = openEnd(client);
    if (planned === undefined) return;
    const known = planned - serverNow();
    // The old end is no end of the new session.
    const left = Math.max(known, newSessionWait(client));
    if (left <= 0) {
      void lockAtEnd(client).then(look);
      return;
    }
    ask(left, planned);
    timer = setTimeout(look, Math.min(left, LONGEST_WAIT));
  }

  const stop = client.getQueryCache().subscribe(() => {
    if (openEnd(client) !== planned) look();
  });
  // Before the first picture of a tab that was hidden.
  document.addEventListener("visibilitychange", look);
  look();
  return () => {
    isStopped = true;
    stop();
    clearTimeout(timer);
    document.removeEventListener("visibilitychange", look);
  };
}
