import { useLayoutEffect, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { startUnlockCheck } from "../../session/startCheck";
import type { SecretKind } from "../../session/VaultCodeForm";
import type { StartedCheck, VaultCodeProblem } from "../../session/vaultCode";
import { holdActivity } from "../watchActivity";
import type { NewCode } from "./useNewCode";

export interface Continue {
  isRunning: boolean;
  startCheck: (kind: SecretKind) => Promise<StartedCheck>;
  onPassed: () => void;
  onStopped: (problem: VaultCodeProblem) => void;
}

/** Opens the vault with the tested code, so that the set-up can go on. It never gets the code. */
export function useContinue({ goTo, readAgain }: NewCode): Continue {
  const [isRunning, setRunning] = useState(false);
  // The unlock gives this browser a new session. It is the second call, so the hold is there before it.
  useLayoutEffect(() => (isRunning ? holdActivity() : undefined), [isRunning]);
  return {
    isRunning,
    startCheck: (methodKind) => {
      setRunning(true);
      return startUnlockCheck({ purpose: "UNLOCK", methodKind });
    },
    onPassed: () => {
      setRunning(false);
      goTo("KEY_HIDDEN");
    },
    onStopped: (problem) => {
      setRunning(false);
      if (problem.mistake !== "FAULT") return;
      const { fault } = problem;
      // Another tab has started again or has ended the set-up.
      if (fault instanceof ApiFault && fault.code === "state_conflict") {
        readAgain("CHANGED");
      }
    },
  };
}
