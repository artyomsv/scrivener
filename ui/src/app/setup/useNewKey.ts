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

interface Facts {
  /** Null: this page does not know how many keys were before. */
  keyNumber: number | null;
  madeAt: string;
}

export interface NewKey {
  /** An older paper can exist, and it opens nothing now. */
  isReplaced: boolean;
  isBusy: boolean;
  /** What the last call threw. */
  fault: unknown;
  sheet: RefObject<PaperSheet | null>;
  /** What the sheet says about the key. */
  facts: Facts;
  show: () => Promise<void>;
  /** The person has the key on paper, and its test comes next. */
  goOn: () => Promise<void>;
  /** The method of the newest key that was made here. */
  madeId: () => string;
}

interface NewKeyInput {
  readVault: () => Promise<VaultView>;
  newCode: NewCode;
}

export function methodOf(
  { methods }: VaultView,
  wanted: MethodView["kind"],
): MethodView | undefined {
  return methods.find(({ kind }) => kind === wanted);
}

/** The newest key that this page has made. */
interface LastKey {
  id: string;
  number: number | null;
  /** It can be on a paper. */
  isShown: boolean;
}

/**
 * The service gives no number yet. So this page counts its own keys, and after a reload or a key from
 * another tab it does not know the number. Two papers with one number would be worse than none.
 */
function nextNumber(
  old: MethodView | undefined,
  last: LastKey | undefined,
): number | null {
  if (old === undefined) return 1;
  if (last?.id !== old.id || last.number === null) return null;
  return last.isShown ? last.number + 1 : last.number;
}

/** Step 6 of part 01, section 9. No state here holds the key. */
export function useNewKey({
  readVault,
  newCode: { goTo, readAgain },
}: NewKeyInput): NewKey {
  const { isBusy, fault, run } = useWork();
  const [facts, setFacts] = useState<Facts>({ keyNumber: null, madeAt: "" });
  const sheet = useRef<PaperSheet>(null);
  const last = useRef<LastKey>(undefined);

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
    const keyNumber = nextNumber(old, last.current);
    const made: LastKey = { id: methodId, number: keyNumber, isShown: false };
    last.current = made;
    const key = await makeRecoveryKey(keyNumber, () =>
      startUnlockCheck({
        purpose: "ENROL_METHOD",
        methodKind: "RECOVERY_KEY",
        methodId,
      }),
    );
    made.isShown = true;
    // The sheet must be there before it can take the key.
    flushSync(() => {
      setFacts({ keyNumber, madeAt: createdAt });
      goTo("KEY_SHOWN");
    });
    sheet.current?.put(key);
  }

  /** Another tab can have made a newer key. Then nobody must type this one from the paper. */
  async function isNewest(): Promise<boolean> {
    try {
      const vault = await readVault();
      return methodOf(vault, "RECOVERY_KEY")?.id === last.current?.id;
    } catch {
      // The test of the key says what is wrong.
      return true;
    }
  }

  return {
    isBusy,
    fault,
    sheet,
    facts,
    isReplaced: facts.keyNumber !== 1,
    madeId: () => last.current?.id ?? "",
    goOn: () =>
      run(async () => {
        if (await isNewest()) goTo("KEY_CHECK");
        else readAgain("CHANGED");
      }),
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
