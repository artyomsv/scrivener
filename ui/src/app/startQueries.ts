import { type QueryClient, queryOptions } from "@tanstack/react-query";
import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import { READS } from "../api/queryKeys";
import { react } from "../api/reactions";
import { confirmLock } from "../session/lockedPage";
import { isLoggedIn } from "../session/lockPage";
import { freeOpenedReads } from "../session/openPeriod";
import { tellTabs } from "../session/tabMessages";
import { setSupportFacts } from "./errors/supportFacts";

const LOGIN_ENDED = { status: 401, code: "login_required" };

/** The service knows no login. */
function endLogin(client: QueryClient): void {
  if (isLoggedIn(client)) {
    // This page knew one, so it has ended. That has one rule, also when another call hears it first.
    react(new ApiFault(LOGIN_ENDED, "GET"));
  } else {
    // All tabs have one login. A logout in a new tab (middle click) tells the old tabs only here.
    tellTabs("logged-out");
  }
}

/** Who uses the app, and how far the vault is open. */
export const meQuery = queryOptions({
  queryKey: READS["/api/me"],
  queryFn: async ({ client, signal }) => {
    const me = await apiFetch("/api/me", { signal, userAction: false });
    setSupportFacts({ version: me.version });
    if (me.appState !== "OPEN") {
      freeOpenedReads();
      confirmLock();
    }
    if (me.appState === "ANONYMOUS") endLogin(client);
    return me;
  },
});

export const publicConfigQuery = queryOptions({
  queryKey: READS["/api/public-config"],
  queryFn: ({ signal }) =>
    apiFetch("/api/public-config", { signal, userAction: false }),
});
