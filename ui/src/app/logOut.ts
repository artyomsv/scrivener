import type { QueryClient } from "@tanstack/react-query";
import { holdPolling } from "../api/changes";
import { lockPage } from "../session/lockPage";
import { dropFilesAtLogout } from "../session/filesAtLogout";
import {
  dropDeletionEnd,
  dropReturnPath,
  keepStartReason,
  type StartReason,
} from "../session/returnPath";
import { openPath } from "./browserPage";
import { LOGOUT_PATH } from "./shell/navigation";
import { holdActivity } from "./watchActivity";

/** Longer than the service waits for the end of the vault sessions (L04), with the way over the login service. */
const LONGEST_LOGOUT = 20_000;

/**
 * Before the page itself ends the login. A poll or an activity call that starts after the end of the login
 * gets an error, and the browser writes it to the console. No event says that a page load has failed or was
 * stopped, only this page is still there after some time. Then it asks again, because it must hear of a lock.
 */
export function holdForLogout(): void {
  setTimeout(holdPolling(), LONGEST_LOGOUT);
  setTimeout(holdActivity(), LONGEST_LOGOUT);
}

/**
 * The logout is a page of the service. Before it, this page and the other tabs are empty. The page of the
 * account also ends like this, with the reason that the account is deleted.
 */
export function logOut(
  client: QueryClient,
  reason: StartReason = "LOGGED_OUT",
): void {
  holdForLogout();
  lockPage(client, "LOGOUT");
  // After the lock, because the guard keeps the path then. The next user of this tab must not get it.
  dropReturnPath();
  // Not at a logout of another tab: this tab can be the one that waits for the end of a deletion.
  dropDeletionEnd();
  dropFilesAtLogout();
  keepStartReason(reason);
  openPath(LOGOUT_PATH);
}
