import { queryOptions, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { apiFetch } from "../../api/apiFetch";
import type { MethodView, VaultView } from "../../api/generated";
import { READS } from "../../api/queryKeys";
import { FLAGS, navigationOf } from "../flags";
import { PAGES } from "../pages";
import { meQuery } from "../startQueries";
import { LOADING } from "./SetupFrame";
import { type CodeCheck, useCodeCheck } from "./useCodeCheck";
import { type CodePart, useNewCode } from "./useNewCode";

export type Part = "PRIVACY" | typeof LOADING | CodePart;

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
function partOf(vault: VaultView): CodePart {
  switch (codeOf(vault)?.state) {
    case undefined:
      return "HIDDEN";
    case "UNTESTED":
      return "AGAIN";
    case "ENROLLED":
      return "CHECK";
    case "ACTIVE":
      return "NEXT";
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
  }

  const codeCheck: CodeCheck = useCodeCheck({
    methodId: () => newCode.savedId() ?? codeOf(vault.data)?.id ?? "",
    goTo: newCode.goTo,
    readAgain,
  });
  const admin =
    user === undefined
      ? undefined
      : navigationOf(PAGES, [], FLAGS, user).find(({ nav }) => nav === "admin");
  return {
    part: partNow(),
    newCode,
    codeCheck,
    hasVault,
    vault,
    adminPath: admin?.path as `/${string}` | undefined,
    toCode: () => {
      setRead(true);
    },
  };
}
