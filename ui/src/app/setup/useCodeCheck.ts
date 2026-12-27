import { useState } from "react";
import { ApiFault } from "../../api/apiError";
import type { VaultView } from "../../api/generated";
import { startUnlockCheck } from "../../session/startCheck";
import type { StartedCheck, VaultCodeProblem } from "../../session/vaultCode";
import { CHANGED, isTestFailed } from "./testFaults";
import { isAnswerLost, useLostAnswer } from "./useLostAnswer";
import type { NewCode } from "./useNewCode";
import { codeOf } from "./vaultQuery";

export interface CodeCheck {
  /** Another valid code was entered. */
  hasFailed: boolean;
  isRunning: boolean;
  startCheck: () => Promise<StartedCheck>;
  onPassed: () => void;
  onStopped: (problem: VaultCodeProblem) => void;
  /** Before a new code: the notice belongs to the old one. */
  forget: () => void;
}

interface CodeCheckInput {
  methodId: () => string;
  readVault: () => Promise<VaultView>;
  newCode: NewCode;
  /** The logout runs. */
  isLeaving: boolean;
}

/** Step 5 of part 01, section 9. It never gets the code. */
export function useCodeCheck({
  methodId,
  readVault,
  newCode: { goTo, readAgain, dropReason },
  isLeaving,
}: CodeCheckInput): CodeCheck {
  const [hasFailed, setFailed] = useState(false);
  const [isRunning, setRunning] = useState(false);
  const goOn = (vault: VaultView) => {
    const code = codeOf(vault);
    // Another tab can have tested its own code while this one was wrong. So the person enters the code once
    // more, and then it is clear which one opens the vault.
    if (code?.id === methodId() && code.state === "ACTIVE")
      readAgain("CHANGED");
  };
  const lost = useLostAnswer(readVault, goOn, isLeaving);
  return {
    hasFailed,
    isRunning,
    startCheck: () => {
      lost.forget();
      setRunning(true);
      dropReason();
      setFailed(false);
      return startUnlockCheck({
        purpose: "TEST_METHOD",
        methodKind: "VAULT_CODE",
        methodId: methodId(),
      });
    },
    onPassed: () => {
      setRunning(false);
      goTo("KEY_HIDDEN");
    },
    onStopped: (problem) => {
      setRunning(false);
      if (problem.mistake !== "FAULT") {
        setFailed(false);
        return;
      }
      const { fault } = problem;
      setFailed(isTestFailed(fault));
      if (isAnswerLost(fault)) lost.look();
      if (!(fault instanceof ApiFault)) return;
      // The service looks at the vault before the code, so the code can be tested already.
      if (fault.code === "vault_locked") readAgain("LOCKED");
      if (CHANGED.includes(fault.code)) readAgain("CHANGED");
    },
    forget: () => {
      lost.forget();
      setFailed(false);
    },
  };
}
