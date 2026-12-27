import { useEffect, useEffectEvent, useState } from "react";
import { ApiFault } from "../../api/apiError";
import type { VaultView } from "../../api/generated";
import { CHANGED, isTestFailed } from "./testFaults";

const PAUSE_MS = 5000;

/** With these answers, the service has not taken the code or key. */
const REFUSALS = [
  ...CHANGED,
  "vault_locked",
  "check_expired",
  "too_many_requests",
  "login_required",
];

/** The service can have taken the code or key: no answer came, or one that says nothing about it. */
export function isAnswerLost(fault: unknown): boolean {
  if (!(fault instanceof ApiFault)) return true;
  return !isTestFailed(fault) && !REFUSALS.includes(fault.code);
}

export interface LostAnswer {
  look: () => void;
  /** A new try or a new code makes the old answer useless. */
  forget: () => void;
}

/**
 * Reads the vault after a lost answer, again and again until the service gives it. While the logout runs it
 * waits: the login ends, and no step may change behind the dialog.
 */
export function useLostAnswer(
  readVault: () => Promise<VaultView>,
  onRead: (vault: VaultView) => void,
  isLeaving: boolean,
): LostAnswer {
  const [isLooking, setLooking] = useState(false);
  const read = useEffectEvent(readVault);
  const end = useEffectEvent((vault: VaultView) => {
    setLooking(false);
    onRead(vault);
  });

  useEffect(() => {
    if (!isLooking || isLeaving) return undefined;
    let isForgotten = false;
    let pause: number | undefined;
    async function look(): Promise<void> {
      const vault = await read().catch(() => null);
      if (isForgotten) return;
      if (vault === null) {
        pause = window.setTimeout(() => void look(), PAUSE_MS);
      } else {
        end(vault);
      }
    }
    void look();
    return () => {
      isForgotten = true;
      window.clearTimeout(pause);
    };
  }, [isLooking, isLeaving]);

  return {
    look: () => {
      setLooking(true);
    },
    forget: () => {
      setLooking(false);
    },
  };
}
