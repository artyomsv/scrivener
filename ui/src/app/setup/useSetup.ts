import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import type { VaultView } from "../../api/generated";
import { FLAGS, navigationOf } from "../flags";
import { useFreshCheck } from "../freshCheck/useFreshCheck";
import { PAGES } from "../pages";
import { meQuery } from "../startQueries";
import { LOADING } from "./SetupFrame";
import type { SetupPart } from "./parts";
import { type CodeCheck, useCodeCheck } from "./useCodeCheck";
import { useContinue } from "./useContinue";
import { useEnding } from "./useEnding";
import { useKeyCheck } from "./useKeyCheck";
import { type Reason, useNewCode } from "./useNewCode";
import { useNewKey } from "./useNewKey";
import { useWait } from "./useWait";
import { codeOf, vaultQuery } from "./vaultQuery";

export type Part = "PRIVACY" | typeof LOADING | SetupPart;

/** Where a user goes on who comes back (part 01, section 9.1). */
function partOf(vault: VaultView, reason: Reason | null): Part {
  // The guard opens the next page in a moment.
  if (vault.state !== "SETUP") return LOADING;
  switch (codeOf(vault)?.state) {
    case undefined:
      return "HIDDEN";
    case "UNTESTED":
      return "AGAIN";
    case "ENROLLED":
      // Only an open vault can test a code, and only a tested code can open it.
      return reason === "LOCKED" ? "ENDED" : "CHECK";
    case "ACTIVE":
      return reason === "LOCKED" ? "KEY_ENDED" : "CONTINUE";
  }
}

/** What the page shows now, and how it goes on. */
export function useSetup() {
  const client = useQueryClient();
  const { data: user } = useQuery(meQuery);
  const wait = useWait();
  const [isLeaving, setLeaving] = useState(false);
  const newCode = useNewCode(wait.forget);
  const hasVault = user?.appState === "SETUP";
  const isBack = hasVault && newCode.part === null;
  const vault = useQuery({ ...vaultQuery, enabled: isBack });

  const readId = isBack ? vault.data?.id : undefined;
  // Another tab has made a new vault, and that one has no failed tries.
  if (readId !== undefined && (wait.vaultId ?? readId) !== readId) {
    wait.forget();
  }
  const vaultId = () => newCode.vaultId() ?? vault.data?.id;

  function partNow(): Part {
    if (newCode.part !== null) return newCode.part;
    if (!hasVault) return "PRIVACY";
    return vault.data === undefined
      ? LOADING
      : partOf(vault.data, newCode.reason);
  }

  const readVault = () => client.query(vaultQuery);
  const codeCheck: CodeCheck = useCodeCheck({
    methodId: () => newCode.savedId() ?? codeOf(vault.data)?.id ?? "",
    readVault,
    newCode,
    isLeaving,
  });
  const freshCheck = useFreshCheck();
  const newKey = useNewKey({ readVault, newCode, freshCheck });
  const keyCheck = useKeyCheck({
    methodId: newKey.madeId,
    readVault,
    newCode,
    isLeaving,
  });
  const ending = useEnding();
  const continued = useContinue(newCode);
  const admin =
    user === undefined
      ? undefined
      : navigationOf(PAGES, [], FLAGS, user).find(({ nav }) => nav === "admin");
  return {
    part: partNow(),
    newCode,
    codeCheck: wait.watch(codeCheck, vaultId),
    newKey,
    asked: freshCheck.asked,
    keyCheck: wait.watch(keyCheck, vaultId),
    ending,
    continued: wait.watch(continued, vaultId),
    wait,
    /** The vault is ready and open, and this page did not do it. */
    isOver: user?.appState === "OPEN" && newCode.part === null,
    hasVault,
    vault,
    onLeaving: (isNow: boolean, isLate = false) => {
      setLeaving(isNow);
      // A slow logout can have ended the login. Then the guard opens the welcome page.
      if (isLate) void client.invalidateQueries({ queryKey: meQuery.queryKey });
    },
    adminPath: admin?.path as `/${string}` | undefined,
    toCode: () => {
      newCode.goTo("HIDDEN");
    },
  };
}
