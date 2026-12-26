import { useState } from "react";
import { ApiFault } from "../../api/apiError";
import { startUnlockCheck } from "../../session/startCheck";
import type { SecretKind } from "../../session/VaultCodeForm";
import type { StartedCheck, VaultCodeProblem } from "../../session/vaultCode";
import type { SetupPart } from "./parts";

export interface Continue {
  isRunning: boolean;
  startCheck: (kind: SecretKind) => Promise<StartedCheck>;
  onPassed: () => void;
  onStopped: (problem: VaultCodeProblem) => void;
}

/** Opens the vault with the tested code, so that the set-up can go on. It never gets the code. */
export function useContinue(
  goTo: (part: SetupPart) => void,
  readAgain: () => void,
): Continue {
  const [isRunning, setRunning] = useState(false);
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
        readAgain();
      }
    },
  };
}
