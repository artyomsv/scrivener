import type { QueryClient } from "@tanstack/react-query";
import { flushSync } from "react-dom";
import { runEach } from "../api/openedData";
import { forgetOpened } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { whenStaying } from "./leaving";
import { type LockCall, lockedPage, setLockedPage } from "./lockedPage";
import { endOpenPeriod, holdOpenedReads } from "./openPeriod";
import { dropPageState } from "./pageState";
import { type TabMessage, tellTabs } from "./tabMessages";

/**
 * "REFUSED": the service said that the vault is locked. The caller tells the other tabs, because the answer can
 * be for the session before a new unlock (app/lockAsTold.ts). "OTHER_TAB": a message came, so nobody else must
 * hear it again. "TIMED_OUT": the end that this tab knows is over. Another tab can know a later one, so
 * each tab decides for itself.
 */
export type LockCause =
  "USER_LOCK" | "LOGOUT" | "REFUSED" | "OTHER_TAB" | "TIMED_OUT";

const MESSAGES: Readonly<Record<LockCause, TabMessage | null>> = {
  USER_LOCK: "locked",
  LOGOUT: "logged-out",
  REFUSED: null,
  OTHER_TAB: null,
  TIMED_OUT: null,
};

/** The set-up goes on after a lock, and the other two have no vault to lock. */
const NOT_LOCKED = ["ANONYMOUS", "NO_VAULT", "SETUP", "CLOSING"];

const LOGIN = { queryKey: ["login"] };

function appStateOf(client: QueryClient): string | undefined {
  const me = client.getQueryData<{ appState?: string }>(READS["/api/me"]);
  return me?.appState;
}

/** True if there is nothing more to clear. An answer from before an unlock does not count. */
export function isPageLocked(client: QueryClient): boolean {
  if (lockedPage().isLocked) return true;
  const isOld = client.getQueryState(READS["/api/me"])?.isInvalidated === true;
  return !isOld && appStateOf(client) === "LOCKED";
}

/** True if this page shows an open vault and knows of no lock. */
export function isPageOpen(client: QueryClient): boolean {
  return !lockedPage().isLocked && appStateOf(client) === "OPEN";
}

/** False as long as the page does not know the user. */
export function isLoggedIn(client: QueryClient): boolean {
  const state = appStateOf(client);
  return state !== undefined && state !== "ANONYMOUS";
}

/** False as long as the page does not know the user. */
export function isLoggedOut(client: QueryClient): boolean {
  return appStateOf(client) === "ANONYMOUS";
}

/** Also for a page that the browser keeps: what it holds of the open vault goes away. */
export function clearPage(client: QueryClient, next: () => void): void {
  // The lock stops each call. For data that stays, that would be an error on the page.
  const asked = client
    .getQueryCache()
    .findAll({ ...LOGIN, fetchStatus: "fetching" });
  runEach([
    () => {
      void client.cancelQueries(LOGIN);
    },
    endOpenPeriod,
    () => {
      forgetOpened(client);
    },
    // A page that stays, for example after another login, must not keep a row or a form of the person
    // before. The next step shows the new page at once.
    dropPageState,
    // The last one: the locked page can ask for something while it is drawn, and nobody would repeat a
    // call that a later step stops. It comes at once, and not with the next picture of the browser.
    () => {
      flushSync(next);
    },
  ]);
  whenStaying(client, () => {
    for (const { queryKey } of asked) {
      void client.refetchQueries({ queryKey, exact: true, type: "active" });
    }
  });
}

/**
 * The steps 1 to 6 of part 08, section 4, in one go. The guard does step 7, because it sees a locked
 * vault. The caller sends the lock call after it.
 *
 * @param call that follows at once. It must be there from the first picture on, else the page says for a
 *     moment that nobody is sure, and a screen reader reads it
 */
export function lockPage(
  client: QueryClient,
  cause: LockCause,
  call?: LockCall,
): void {
  const isLocked = !NOT_LOCKED.includes(appStateOf(client) ?? "");
  // After "REFUSED" the service has locked already. meQuery ends it.
  if (isLocked && cause !== "REFUSED") holdOpenedReads();
  clearPage(client, () => {
    setLockedPage({
      isLocked,
      ...(isLocked && cause === "REFUSED" && { isSure: true }),
      ...(call !== undefined && { call }),
    });
  });
  const message = MESSAGES[cause];
  if (message !== null) tellTabs(message);
}
