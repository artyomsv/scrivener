import { queryOptions, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { apiFetch } from "../../api/apiFetch";
import type { MethodView, VaultView } from "../../api/generated";
import { READS } from "../../api/queryKeys";
import { FLAGS, navigationOf } from "../flags";
import { PAGES } from "../pages";
import { meQuery } from "../startQueries";
import { LOADING } from "./SetupFrame";
import type { SetupPart } from "./parts";
import { type CodeCheck, useCodeCheck } from "./useCodeCheck";
import { useContinue } from "./useContinue";
import { useNewCode } from "./useNewCode";
import { useNewKey } from "./useNewKey";

export type Part = "PRIVACY" | typeof LOADING | SetupPart;

/** Not from the memory: another tab can have changed the vault. */
const vaultQuery = queryOptions({
  queryKey: READS["/api/vault"],
  queryFn: ({ signal }) =>
    apiFetch("/api/vault", { signal, userAction: false }),
  staleTime: 0,
  gcTime: 0,
});

function codeOf(vault: VaultView | undefined): MethodView | undefined {
  return vault?.methods.find(({ kind }) => kind === "VAULT_CODE");
}

/** Where a user goes on who comes back (part 01, section 9.1). */
function partOf(vault: VaultView): SetupPart {
  switch (codeOf(vault)?.state) {
    case undefined:
      return "HIDDEN";
    case "UNTESTED":
      return "AGAIN";
    case "ENROLLED":
      return "CHECK";
    case "ACTIVE":
      return "CONTINUE";
  }
}

/** What the page shows now, and how it goes on. */
export function useSetup() {
  const client = useQueryClient();
  const { data: user } = useQuery(meQuery);
  const [hasRead, setRead] = useState(false);
  const newCode = useNewCode();
  const hasVault = user?.appState === "SETUP";
  const isBack = hasVault && !hasRead && newCode.part === null;
  const vault = useQuery({ ...vaultQuery, enabled: isBack });

  function partNow(): Part {
    if (newCode.part !== null) return newCode.part;
    if (hasRead) return "HIDDEN";
    if (!hasVault) return "PRIVACY";
    return vault.data === undefined ? LOADING : partOf(vault.data);
  }

  /** The service knows another state than this page. */
  function readAgain(): void {
    setRead(false);
    newCode.goTo(null);
    void client.resetQueries({ queryKey: vaultQuery.queryKey });
    // Another tab can have ended the set-up. Then the guard opens the next page.
    void client.invalidateQueries({ queryKey: READS["/api/me"] });
  }

  const codeCheck: CodeCheck = useCodeCheck({
    methodId: () => newCode.savedId() ?? codeOf(vault.data)?.id ?? "",
    goTo: newCode.goTo,
    readAgain,
  });
  const newKey = useNewKey({
    readVault: () => client.fetchQuery(vaultQuery),
    goTo: newCode.goTo,
    readAgain,
  });
  const continued = useContinue(newCode.goTo, readAgain);
  const admin =
    user === undefined
      ? undefined
      : navigationOf(PAGES, [], FLAGS, user).find(({ nav }) => nav === "admin");
  return {
    part: partNow(),
    newCode,
    codeCheck,
    newKey,
    continued,
    hasVault,
    vault,
    adminPath: admin?.path as `/${string}` | undefined,
    toCode: () => {
      setRead(true);
    },
  };
}
