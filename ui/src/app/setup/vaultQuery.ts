import { queryOptions } from "@tanstack/react-query";
import { apiFetch } from "../../api/apiFetch";
import type { MethodView, VaultView } from "../../api/generated";
import { READS } from "../../api/queryKeys";
import { meQuery } from "../startQueries";

/** Not from the memory: another tab can have changed the vault. */
export const vaultQuery = queryOptions({
  queryKey: READS["/api/vault"],
  queryFn: async ({ client, signal }) => {
    const vault = await apiFetch("/api/vault", { signal, userAction: false });
    // Another tab has ended the set-up. With the new state of the user, the guard opens the right page.
    if (vault.state !== "SETUP") {
      await client.query({ ...meQuery, staleTime: 0 });
    }
    return vault;
  },
  staleTime: 0,
  gcTime: 0,
});

export function codeOf(vault: VaultView | undefined): MethodView | undefined {
  return vault?.methods.find(({ kind }) => kind === "VAULT_CODE");
}
