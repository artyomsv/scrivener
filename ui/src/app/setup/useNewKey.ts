import { type RefObject, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { ApiFault } from "../../api/apiError";
import type { MethodView, VaultView } from "../../api/generated";
import type { PaperSheet } from "../../session/RecoveryKeySheet";
import { makeRecoveryKey } from "../../session/recoveryKey";
import { startUnlockCheck } from "../../session/startCheck";
import { useText } from "../../i18n/useText";
import type { FreshCheck } from "../freshCheck/useFreshCheck";
import { storeMethod } from "./newMethod";
import type { NewCode } from "./useNewCode";
import { useWork } from "./useWork";

interface Facts {
  /** Null: the service cannot read the number. */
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
  freshCheck: FreshCheck;
}

export function methodOf(
  { methods }: VaultView,
  wanted: MethodView["kind"],
): MethodView | undefined {
  return methods.find(({ kind }) => kind === wanted);
}

/** Part 03, section 9: without a number, it is the first key when its content can be read. */
function numberOf(method: MethodView): number | null {
  const { keyNumber, contentDamaged, oldKeyMissing } = method;
  return contentDamaged === true || oldKeyMissing === true
    ? null
    : (keyNumber ?? 1);
}

/** Step 6 of part 01, section 9. No state here holds the key. */
export function useNewKey({
  readVault,
  newCode: { goTo, readAgain },
  freshCheck: { confirm },
}: NewKeyInput): NewKey {
  const text = useText();
  const { isBusy, fault, run } = useWork();
  const [facts, setFacts] = useState<Facts>({ keyNumber: null, madeAt: "" });
  const sheet = useRef<PaperSheet>(null);
  const lastId = useRef("");

  /** A saved key can be on a paper, so its end needs a fresh check. Null: the person did not confirm. */
  async function storeKey(
    old: MethodView | undefined,
  ): Promise<MethodView | null> {
    const idempotencyKey = crypto.randomUUID();
    const store = (checkId?: string) =>
      storeMethod(
        {
          kind: "RECOVERY_KEY",
          ...(old === undefined ? {} : { replaces: old.id }),
        },
        idempotencyKey,
        checkId,
      );
    if (old?.state !== "ENROLLED") return store();
    const confirmed = await confirm(
      {
        purpose: "REPLACE_RECOVERY_KEY",
        words: text("setup.want_new_key"),
        onlyCode: true,
      },
      store,
    );
    return confirmed?.result ?? null;
  }

  async function makeKey(): Promise<void> {
    // Each time new: another tab can have made a key, and an answer can get lost.
    const vault = await readVault();
    const isReady = methodOf(vault, "VAULT_CODE")?.state === "ACTIVE";
    if (vault.state !== "SETUP" || !isReady) {
      readAgain("CHANGED");
      return;
    }
    const made = await storeKey(methodOf(vault, "RECOVERY_KEY"));
    if (made === null) return;
    const { id: methodId, createdAt } = made;
    const keyNumber = numberOf(made);
    lastId.current = methodId;
    const key = await makeRecoveryKey(keyNumber, () =>
      startUnlockCheck({
        purpose: "ENROL_METHOD",
        methodKind: "RECOVERY_KEY",
        methodId,
      }),
    );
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
      return methodOf(vault, "RECOVERY_KEY")?.id === lastId.current;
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
    madeId: () => lastId.current,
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
