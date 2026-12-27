import { useEffect, useRef, useState } from "react";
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
  const endHold = useRef<() => void>(undefined);
  function end(): void {
    endHold.current?.();
    setRunning(false);
  }
  useEffect(
    () => () => {
      endHold.current?.();
    },
    [],
  );
  return {
    isRunning,
    startCheck: (methodKind) => {
      setRunning(true);
      // The unlock gives this browser a new session.
      endHold.current?.();
      endHold.current = holdActivity();
      return startUnlockCheck({ purpose: "UNLOCK", methodKind });
    },
    onPassed: () => {
      end();
      goTo("KEY_HIDDEN");
    },
    onStopped: (problem) => {
      end();
      if (problem.mistake !== "FAULT") return;
      const { fault } = problem;
      // Another tab has started again or has ended the set-up.
      if (fault instanceof ApiFault && fault.code === "state_conflict") {
        readAgain("CHANGED");
      }
    },
  };
}
