import { queryOptions } from "@tanstack/react-query";
import { apiFetch } from "../api/apiFetch";
import { READS } from "../api/queryKeys";
import { setSupportFacts } from "./errors/supportFacts";

/** Who uses the app, and how far the vault is open. */
export const meQuery = queryOptions({
  queryKey: READS["/api/me"],
  queryFn: async ({ signal }) => {
    const me = await apiFetch("/api/me", { signal, userAction: false });
    setSupportFacts({ version: me.version });
    return me;
  },
});

export const publicConfigQuery = queryOptions({
  queryKey: READS["/api/public-config"],
  queryFn: ({ signal }) =>
    apiFetch("/api/public-config", { signal, userAction: false }),
});
