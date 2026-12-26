import { useState } from "react";
import { ApiFault } from "../../api/apiError";
import { startUnlockCheck } from "../../session/startCheck";
import type { StartedCheck, VaultCodeProblem } from "../../session/vaultCode";
import type { SetupPart } from "./parts";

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
  goTo: (part: SetupPart) => void;
  readAgain: () => void;
}

/** Another tab has started again or has tested the code, or an answer got lost. */
const CHANGED = ["not_found", "state_conflict", "unlock_failed"];

export function isTestFailed(fault: unknown): boolean {
  return fault instanceof ApiFault && fault.code === "method_test_failed";
}

/** Step 5 of part 01, section 9. It never gets the code. */
export function useCodeCheck({
  methodId,
  goTo,
  readAgain,
}: CodeCheckInput): CodeCheck {
  const [hasFailed, setFailed] = useState(false);
  const [isRunning, setRunning] = useState(false);
  return {
    hasFailed,
    isRunning,
    startCheck: () => {
      setRunning(true);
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
      if (!(fault instanceof ApiFault)) return;
      // Only an open vault can test a code, and only a tested code can open it.
      if (fault.code === "vault_locked") goTo("ENDED");
      if (CHANGED.includes(fault.code)) readAgain();
    },
    forget: () => {
      setFailed(false);
    },
  };
}
