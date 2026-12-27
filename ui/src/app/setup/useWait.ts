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
  /** The vault of the failed tries. Undefined: no wait runs, or nobody knows the vault. */
  vaultId: string | undefined;
  /** The calls of a form, which also begin the wait after too many tries. "vaultId": what the form opens. */
  watch: <T extends Calls>(calls: T, vaultId: () => string | undefined) => T;
}

interface Running {
  end: WaitEnd | null;
  vaultId?: string | undefined;
}

const NONE: Running = { end: null };

/**
 * The service counts the tries of the person, not of one step. So all steps have the same wait, and it also
 * ends while a step without a form is open.
 */
export function useWait(): Wait {
  const [{ end, vaultId }, setRunning] = useState(NONE);
  const forget = useCallback(() => {
    setRunning(NONE);
  }, []);
  useWaitOver(end, forget);
  return {
    end,
    forget,
    vaultId,
    watch: (calls, idNow) => ({
      ...calls,
      onStopped: (problem: VaultCodeProblem) => {
        calls.onStopped(problem);
        if (problem.mistake !== "FAULT") return;
        const seconds = secondsToWait(problem.fault);
        if (seconds === undefined) return;
        setRunning({ end: endAfter(seconds), vaultId: idNow() });
      },
    }),
  };
}
