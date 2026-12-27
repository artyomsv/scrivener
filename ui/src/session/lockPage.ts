import type { QueryClient } from "@tanstack/react-query";
import { flushSync } from "react-dom";
import { runEach } from "../api/openedData";
import { forgetOpened } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { type LockCall, lockedPage, setLockedPage } from "./lockedPage";
import { endOpenPeriod, holdOpenedReads } from "./openPeriod";
import { type TabMessage, tellTabs } from "./tabMessages";

/**
 * "REFUSED": the service said that the vault is locked. "OTHER_TAB": a message came, so nobody else must
 * hear it again. "TIMED_OUT": the end that this tab knows is over. Another tab can know a later one, so
 * each tab decides for itself.
 */
export type LockCause =
  "USER_LOCK" | "LOGOUT" | "REFUSED" | "OTHER_TAB" | "TIMED_OUT";

const MESSAGES: Readonly<Record<LockCause, TabMessage | null>> = {
  USER_LOCK: "locked",
  LOGOUT: "logged-out",
  REFUSED: "locked",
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
  const cancel = (): void => {
    void client.cancelQueries(LOGIN);
  };
  const forget = (): void => {
    forgetOpened(client);
  };
  const draw = (): void => {
    flushSync(next);
  };
  const fault = (globalThis as { testFault?: string }).testFault;
  switch (fault) {
    case "A":
      runEach([cancel, draw, endOpenPeriod, forget]);
      break;
    case "B":
      runEach([cancel, endOpenPeriod, draw, forget]);
      break;
    case "C":
      runEach([cancel, forget, draw, endOpenPeriod]);
      break;
    case "D":
      runEach([cancel, endOpenPeriod, draw]);
      break;
    case "F":
      runEach([cancel, endOpenPeriod, forget, draw]);
      break;
    default:
      for (const step of [cancel, endOpenPeriod, forget, draw]) step();
  }
  for (const { queryKey } of fault === "F" ? [] : asked) {
    void client.refetchQueries({ queryKey, exact: true, type: "active" });
  }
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
