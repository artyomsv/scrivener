import { type QueryClient, queryOptions } from "@tanstack/react-query";
import { apiFetch } from "../api/apiFetch";
import { READS } from "../api/queryKeys";
import { confirmLock } from "../session/lockedPage";
import { keepStartReason } from "../session/returnPath";
import { freeOpenedReads } from "../session/openPeriod";
import { tellTabs } from "../session/tabMessages";
import { setSupportFacts } from "./errors/supportFacts";

/** The service knows no login. */
function endLogin(client: QueryClient): void {
  if (client.getQueryData(READS["/api/me"]) === undefined) {
    keepStartReason("LOGIN_ENDED");
  }
  tellTabs("logged-out");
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
