import { useState } from "react";
import { ApiFault } from "../../api/apiError";
import type { VaultView } from "../../api/generated";
import { startUnlockCheck } from "../../session/startCheck";
import type { StartedCheck, VaultCodeProblem } from "../../session/vaultCode";
import { CHANGED, isTestFailed } from "./useCodeCheck";
import type { NewCode } from "./useNewCode";
import { methodOf } from "./useNewKey";

export interface KeyCheck {
  /** Another valid key was typed. */
  hasFailed: boolean;
  isRunning: boolean;
  startCheck: () => Promise<StartedCheck>;
  onPassed: () => void;
  onStopped: (problem: VaultCodeProblem) => void;
  makeNewKey: () => void;
}

interface KeyCheckInput {
  methodId: () => string;
  readVault: () => Promise<VaultView>;
  newCode: NewCode;
}

/** Step 7 of part 01, section 9. It never gets the key. */
export function useKeyCheck({
  methodId,
  readVault,
  newCode: { goTo, readAgain },
}: KeyCheckInput): KeyCheck {
  const [hasFailed, setFailed] = useState(false);
  const [isRunning, setRunning] = useState(false);

  /** The service can have taken the key, and only its answer got lost. */
  async function hasPassed(): Promise<boolean> {
    try {
      const vault = await readVault();
      const key = methodOf(vault, "RECOVERY_KEY");
      const isTested = key?.id === methodId() && key.state === "ACTIVE";
      return vault.state === "ACTIVE" && isTested;
    } catch {
      return false;
    }
  }

  async function lookAgain(): Promise<void> {
    if (await hasPassed()) goTo("WARNING");
    else readAgain("CHANGED");
    setRunning(false);
  }

  return {
    hasFailed,
    isRunning,
    startCheck: () => {
      setRunning(true);
      setFailed(false);
      return startUnlockCheck({
        purpose: "TEST_METHOD",
        methodKind: "RECOVERY_KEY",
        methodId: methodId(),
      });
    },
    onPassed: () => {
      setRunning(false);
      goTo("WARNING");
    },
    onStopped: (problem) => {
      const fault = problem.mistake === "FAULT" ? problem.fault : null;
      const code = fault instanceof ApiFault ? fault.code : "";
      if (CHANGED.includes(code)) {
        void lookAgain();
        return;
      }
      setRunning(false);
      setFailed(isTestFailed(fault));
      if (code === "vault_locked") goTo("KEY_ENDED");
    },
    makeNewKey: () => {
      setFailed(false);
      goTo("KEY_HIDDEN");
    },
  };
}
