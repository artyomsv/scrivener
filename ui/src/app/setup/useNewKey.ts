import { type RefObject, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { ApiFault } from "../../api/apiError";
import type { MethodView, VaultView } from "../../api/generated";
import type { PaperSheet } from "../../session/RecoveryKeySheet";
import { makeRecoveryKey } from "../../session/recoveryKey";
import { startUnlockCheck } from "../../session/startCheck";
import { storeMethod } from "./newMethod";
import type { NewCode } from "./useNewCode";
import { useWork } from "./useWork";

export interface NewKey {
  isBusy: boolean;
  /** What the last call threw. */
  fault: unknown;
  sheet: RefObject<PaperSheet | null>;
  /** What the sheet says about the key. */
  facts: { keyNumber: number; madeAt: string };
  show: () => Promise<void>;
}

interface NewKeyInput {
  readVault: () => Promise<VaultView>;
  newCode: NewCode;
}

function methodOf(
  { methods }: VaultView,
  wanted: MethodView["kind"],
): MethodView | undefined {
  return methods.find(({ kind }) => kind === wanted);
}

/** Step 6 of part 01, section 9. No state here holds the key. */
export function useNewKey({
  readVault,
  newCode: { goTo, readAgain },
}: NewKeyInput): NewKey {
  const { isBusy, fault, run } = useWork();
  const [facts, setFacts] = useState({ keyNumber: 0, madeAt: "" });
  const sheet = useRef<PaperSheet>(null);
  const lastNumber = useRef(0);

  /** The service gives no number yet, so after a reload this page knows only that there was a paper. */
  function nextNumber(old: MethodView | undefined): number {
    const hasPaper = old !== undefined && old.state !== "UNTESTED";
    return Math.max(lastNumber.current, hasPaper ? 1 : 0) + 1;
  }

  async function makeKey(): Promise<void> {
    // Each time new: another tab can have made a key, and an answer can get lost.
    const vault = await readVault();
    const isReady = methodOf(vault, "VAULT_CODE")?.state === "ACTIVE";
    if (vault.state !== "SETUP" || !isReady) {
      readAgain("CHANGED");
      return;
    }
    const old = methodOf(vault, "RECOVERY_KEY");
    const { id: methodId, createdAt } = await storeMethod(
      {
        kind: "RECOVERY_KEY",
        ...(old === undefined ? {} : { replaces: old.id }),
      },
      crypto.randomUUID(),
    );
    const keyNumber = nextNumber(old);
    const key = await makeRecoveryKey(keyNumber, () =>
      startUnlockCheck({
        purpose: "ENROL_METHOD",
        methodKind: "RECOVERY_KEY",
        methodId,
      }),
    );
    lastNumber.current = keyNumber;
    // The sheet must be there before it can take the key.
    flushSync(() => {
      setFacts({ keyNumber, madeAt: createdAt });
      goTo("KEY_SHOWN");
    });
    sheet.current?.put(key);
  }

  return {
    isBusy,
    fault,
    sheet,
    facts,
    show: () =>
      run(async () => {
        try {
          await makeKey();
        } catch (error) {
          const code = error instanceof ApiFault ? error.code : "";
          if (code === "vault_locked") goTo("KEY_ENDED");
          else if (["not_found", "state_conflict"].includes(code))
            readAgain("CHANGED");
          else throw error;
        }
      }),
  };
}
