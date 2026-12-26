import { useCallback, useState } from "react";
import type { VaultCodeProblem } from "../../session/vaultCode";
import { secondsToWait } from "../unlock/unlockFault";
import { endAfter, useWaitOver, type WaitEnd } from "../unlock/waitTime";

interface Calls {
  onStopped: (problem: VaultCodeProblem) => void;
}

export interface Wait {
  /** Null: a new try is possible now. */
  end: WaitEnd | null;
  /** A new vault has no failed tries. */
  forget: () => void;
  /** The calls of a form, which also begin the wait after too many tries. */
  watch: <T extends Calls>(calls: T) => T;
}

/**
 * The service counts the tries of the person, not of one step. So all steps have the same wait, and it also
 * ends while a step without a form is open.
 */
export function useWait(): Wait {
  const [end, setEnd] = useState<WaitEnd | null>(null);
  const forget = useCallback(() => {
    setEnd(null);
  }, []);
  useWaitOver(end, forget);
  return {
    end,
    forget,
    watch: (calls) => ({
      ...calls,
      onStopped: (problem: VaultCodeProblem) => {
        calls.onStopped(problem);
        if (problem.mistake !== "FAULT") return;
        const seconds = secondsToWait(problem.fault);
        if (seconds !== undefined) setEnd(endAfter(seconds));
      },
    }),
  };
}
