import { useCallback, useState } from "react";
import type { VaultCodeProblem } from "../../session/vaultCode";
import { SECOND } from "../unlock/useMinutesLeft";
import { secondsToWait } from "../unlock/unlockFault";

interface Calls {
  onStopped: (problem: VaultCodeProblem) => void;
}

export interface Wait {
  /** The moment when a new try is possible. Null: now. */
  end: number | null;
  onOver: () => void;
  /** The calls of a form, which also begin the wait after too many tries. */
  watch: <T extends Calls>(calls: T) => T;
}

/** The service counts the tries of the person, not of one step. So all steps have the same wait. */
export function useWait(): Wait {
  const [end, setEnd] = useState<number | null>(null);
  const onOver = useCallback(() => {
    setEnd(null);
  }, []);
  return {
    end,
    onOver,
    watch: (calls) => ({
      ...calls,
      onStopped: (problem: VaultCodeProblem) => {
        calls.onStopped(problem);
        if (problem.mistake !== "FAULT") return;
        const seconds = secondsToWait(problem.fault);
        if (seconds !== undefined) setEnd(Date.now() + seconds * SECOND);
      },
    }),
  };
}
