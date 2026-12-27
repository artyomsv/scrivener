import type { QueryClient } from "@tanstack/react-query";
import { lockPage } from "../session/lockPage";
import { dropPendingFiles } from "../session/pendingFiles";
import { dropReturnPath, keepStartReason } from "../session/returnPath";
import { openPath } from "./browserPage";
import { LOGOUT_PATH } from "./shell/navigation";

/** The logout is a page of the service. Before it, this page and the other tabs are empty. */
export function logOut(client: QueryClient): void {
  lockPage(client, "LOGOUT");
  // After the lock, because the guard keeps the path then. The next user of this tab must not get it.
  dropReturnPath();
  dropPendingFiles();
  keepStartReason("LOGGED_OUT");
  openPath(LOGOUT_PATH);
}
