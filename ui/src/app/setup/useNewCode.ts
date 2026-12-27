import { useQueryClient } from "@tanstack/react-query";
import {
  type RefObject,
  useCallback,
  useEffect,
  useRef,
  useState,
} from "react";
import { flushSync } from "react-dom";
import { ApiFault } from "../../api/apiError";
import { apiFetch } from "../../api/apiFetch";
import { READS } from "../../api/queryKeys";
import { startUnlockCheck } from "../../session/startCheck";
import type { CodeToSave } from "../../session/VaultCodeForm";
import { makeVaultCode, type StartedCheck } from "../../session/vaultCode";
import type { CodeSheet } from "../../session/VaultCodeSheet";
import { holdActivity } from "../watchActivity";
import { storeMethod } from "./newMethod";
import { AFTER_LEAVING, type SetupPart } from "./parts";
import { useWork } from "./useWork";
import { codeOf, vaultQuery } from "./vaultQuery";

/** CHANGED: the service knew another state than this page. LOCKED: the vault was closed at the test. */
export type Reason = "CHANGED" | "LOCKED";

interface CodePlace {
  part: SetupPart | null;
  reason: Reason | null;
}

export interface NewCode {
  /** Null: nothing happened here yet, so the state of the vault decides. */
  part: SetupPart | null;
  /** Why the page reads the vault again. */
  reason: Reason | null;
  isBusy: boolean;
  /** What the last call threw. */
  fault: unknown;
  sheet: RefObject<CodeSheet | null>;
  form: RefObject<CodeToSave | null>;
  /** Makes the vault if there is none, and shows a new code. */
  show: (hasVault: boolean) => Promise<void>;
  /**
   * Deletes the empty vault and makes a new one. The page reads the vault first and does not delete a
   * tested code that it sees. With "isTested", the person knows that the code was tested, and has lost it.
   */
  startAgain: (isTested?: boolean) => Promise<void>;
  startCheck: () => Promise<StartedCheck>;
  /** The vault that was made here. Undefined: the page has read it. */
  vaultId: () => string | undefined;
  /** The method that was made here. Undefined: the vault names it. */
  savedId: () => string | undefined;
  goTo: (part: SetupPart) => void;
  /** The state of the vault decides, and the page must ask for it. */
  readAgain: (reason: Reason) => void;
  /** The person goes on, so the notice about the change can go. */
  dropReason: () => void;
  /** The form is empty after a fault, and the sheet still has the code. */
  putBack: () => void;
}

/** Another tab has started again, so the vault or the method of this code is not there any more. */
function isGone(fault: unknown): boolean {
  return (
    fault instanceof ApiFault &&
    ["not_found", "state_conflict"].includes(fault.code)
  );
}

function newKey(): string {
  return crypto.randomUUID();
}

/**
 * The calls of part 01, section 9, steps 2 to 4. No state here holds the code. "onRestarted": the old vault is
 * deleted, and a new one is there.
 */
export function useNewCode(onRestarted: () => void): NewCode {
  const client = useQueryClient();
  const [{ part, reason }, setPlace] = useState<CodePlace>({
    part: null,
    reason: null,
  });
  const { isBusy, fault, run, forget: forgetFault } = useWork();
  const sheet = useRef<CodeSheet>(null);
  const form = useRef<CodeToSave>(null);
  const isMade = useRef(false);
  const madeVaultId = useRef<string>(undefined);
  const methodId = useRef<string>(undefined);
  // The same key at a second try, so a lost answer makes no second vault and no second method.
  // One for each kind of request: the service refuses a key that comes again with another body.
  const vaultKeys = useRef({ make: newKey(), restart: newKey() });
  const methodKey = useRef(newKey());

  const setPart = useCallback((next: SetupPart) => {
    setPlace({ part: next, reason: null });
  }, []);

  useEffect(() => {
    const next = part === null ? undefined : AFTER_LEAVING[part];
    if (next === undefined) return undefined;
    // The browser can keep the whole page for "Back". It must not keep the code or the key.
    function forget(): void {
      flushSync(() => {
        if (next !== undefined) setPart(next);
      });
    }
    window.addEventListener("pagehide", forget);
    return () => {
      window.removeEventListener("pagehide", forget);
    };
  }, [part, setPart]);

  function readAgain(why: Reason): void {
    madeVaultId.current = undefined;
    methodId.current = undefined;
    forgetFault();
    void client.resetQueries({ queryKey: vaultQuery.queryKey });
    // A fast answer must not skip the state "loading". Else the old form stays, with its old error.
    flushSync(() => {
      setPlace({ part: null, reason: why });
    });
  }

  async function makeVault(restart: boolean): Promise<void> {
    // A restart deletes the old vault with its session.
    const endHold = holdActivity();
    const { id } = await apiFetch("/api/vault", {
      method: "POST",
      json: restart ? { restart } : {},
      userAction: true,
      idempotencyKey: vaultKeys.current[restart ? "restart" : "make"],
    }).finally(endHold);
    vaultKeys.current = { make: newKey(), restart: newKey() };
    methodKey.current = newKey();
    isMade.current = true;
    madeVaultId.current = id;
    methodId.current = undefined;
    void client.invalidateQueries({ queryKey: READS["/api/me"] });
  }

  async function makeCode(hasVault: boolean): Promise<void> {
    if (!hasVault && !isMade.current) await makeVault(false);
    const { id } = await storeMethod({ kind: "VAULT_CODE" }, methodKey.current);
    methodId.current = id;
    methodKey.current = newKey();
    const code = await makeVaultCode();
    // The sheet and the form must be there before they can take the code.
    flushSync(() => {
      setPart("SHOWN");
    });
    sheet.current?.put(code);
    form.current?.put(code);
  }

  return {
    part,
    reason,
    isBusy,
    fault,
    sheet,
    form,
    show: (hasVault) =>
      run(async () => {
        try {
          await makeCode(hasVault);
        } catch (error) {
          const isElsewhere =
            error instanceof ApiFault &&
            ["vault_exists", "state_conflict"].includes(error.code);
          if (!isElsewhere) throw error;
          // Another tab has made the vault, and maybe it shows a code.
          setPart("AGAIN");
        }
      }),
    startAgain: (isTested = false) =>
      run(async () => {
        // This tab can be old, and another one has tested the code.
        const vault = await client.query(vaultQuery);
        const isNews = !isTested && codeOf(vault)?.state === "ACTIVE";
        if (vault.state !== "SETUP" || isNews) {
          readAgain("CHANGED");
          return;
        }
        await makeVault(true);
        onRestarted();
        setPart("HIDDEN");
      }),
    startCheck: async () => {
      try {
        return await startUnlockCheck({
          purpose: "ENROL_METHOD",
          methodKind: "VAULT_CODE",
          ...(methodId.current === undefined
            ? {}
            : { methodId: methodId.current }),
        });
      } catch (error) {
        if (isGone(error)) setPart("AGAIN");
        throw error;
      }
    },
    vaultId: () => madeVaultId.current,
    savedId: () => methodId.current,
    goTo: (next) => {
      forgetFault();
      setPart(next);
    },
    readAgain,
    dropReason: () => {
      setPlace((now) => ({ ...now, reason: null }));
    },
    putBack: () => {
      const code = sheet.current?.read() ?? "";
      if (code !== "") form.current?.put(code);
    },
  };
}
