import { queryOptions } from "@tanstack/react-query";
import { apiFetch } from "../api/apiFetch";
import { READS } from "../api/queryKeys";
import { confirmLock } from "../session/lockedPage";
import { freeOpenedReads } from "../session/openPeriod";
import { tellTabs } from "../session/tabMessages";
import { setSupportFacts } from "./errors/supportFacts";

/** Who uses the app, and how far the vault is open. */
export const meQuery = queryOptions({
  queryKey: READS["/api/me"],
  queryFn: async ({ signal }) => {
    const me = await apiFetch("/api/me", { signal, userAction: false });
    setSupportFacts({ version: me.version });
    if (me.appState !== "OPEN") {
      freeOpenedReads();
      confirmLock();
    }
    // All tabs have one login. A logout in a new tab (middle click) tells the old tabs only here.
    if (me.appState === "ANONYMOUS") tellTabs("logged-out");
    return me;
  },
});

export const publicConfigQuery = queryOptions({
  queryKey: READS["/api/public-config"],
  queryFn: ({ signal }) =>
    apiFetch("/api/public-config", { signal, userAction: false }),
});
