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
import { codeOf, vaultQuery } from "./vaultQuery";

/** The answer of the method has no type yet, because the service does not have this path (E10-09). */
function idOf(answer: unknown): string {
  const id =
    typeof answer === "object" && answer !== null && "id" in answer
      ? answer.id
      : undefined;
  if (typeof id !== "string") throw new TypeError("An answer has no ID");
  return id;
}

/**
 * HIDDEN: no code yet. SHOWN: the code is on the page. AGAIN: a code was shown, and it is gone. CHECK: the
 * code is saved and not tested. ENDED: the vault closed before the test. NEXT: the code is tested.
 */
export type CodePart =
  "HIDDEN" | "SHOWN" | "AGAIN" | "CHECK" | "ENDED" | "NEXT";

/** CHANGED: the service knew another state than this page. LOCKED: the vault was closed at the test. */
export type Reason = "CHANGED" | "LOCKED";

interface Place {
  part: CodePart | null;
  reason: Reason | null;
}

export interface NewCode {
  /** Null: nothing happened here yet, so the state of the vault decides. */
  part: CodePart | null;
  /** Why the page reads the vault again. */
  reason: Reason | null;
  isBusy: boolean;
  /** What the last call threw. */
  fault: unknown;
  sheet: RefObject<CodeSheet | null>;
  form: RefObject<CodeToSave | null>;
  /** Makes the vault if there is none, and shows a new code. */
  show: (hasVault: boolean) => Promise<void>;
  /** Deletes the empty vault and makes a new one, but never a vault with a tested code. */
  startAgain: () => Promise<void>;
  startCheck: () => Promise<StartedCheck>;
  /** The method that was made here. Undefined: the vault names it. */
  savedId: () => string | undefined;
  goTo: (part: CodePart) => void;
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

/** The calls of part 01, section 9, steps 2 to 4. No state here holds the code. */
export function useNewCode(): NewCode {
  const client = useQueryClient();
  const [{ part, reason }, setPlace] = useState<Place>({
    part: null,
    reason: null,
  });
  const [isBusy, setBusy] = useState(false);
  const [fault, setFault] = useState<unknown>(null);
  const sheet = useRef<CodeSheet>(null);
  const form = useRef<CodeToSave>(null);
  const isMade = useRef(false);
  const methodId = useRef<string>(undefined);
  // The same key at a second try, so a lost answer makes no second vault and no second method.
  const vaultKey = useRef(newKey());
  const methodKey = useRef(newKey());

  const setPart = useCallback((next: CodePart) => {
    setPlace({ part: next, reason: null });
  }, []);

  useEffect(() => {
    if (part !== "SHOWN") return undefined;
    // The browser can keep the whole page for "Back". It must not keep the code.
    function forget(): void {
      flushSync(() => {
        setPart("AGAIN");
      });
    }
    window.addEventListener("pagehide", forget);
    return () => {
      window.removeEventListener("pagehide", forget);
    };
  }, [part, setPart]);

  function readAgain(why: Reason): void {
    methodId.current = undefined;
    setFault(null);
    void client.resetQueries({ queryKey: vaultQuery.queryKey });
    // A fast answer must not skip the state "loading". Else the old form stays, with its old error.
    flushSync(() => {
      setPlace({ part: null, reason: why });
    });
  }

  async function makeVault(restart: boolean): Promise<void> {
    await apiFetch("/api/vault", {
      method: "POST",
      json: restart ? { restart } : {},
      userAction: true,
      idempotencyKey: vaultKey.current,
    });
    vaultKey.current = newKey();
    methodKey.current = newKey();
    isMade.current = true;
    methodId.current = undefined;
    void client.invalidateQueries({ queryKey: READS["/api/me"] });
  }

  async function run(work: () => Promise<void>): Promise<void> {
    setBusy(true);
    setFault(null);
    try {
      await work();
    } catch (error) {
      setFault(error);
    }
    setBusy(false);
  }

  async function makeCode(hasVault: boolean): Promise<void> {
    if (!hasVault && !isMade.current) await makeVault(false);
    methodId.current = idOf(
      await apiFetch("/api/vault/methods", {
        method: "POST",
        json: { kind: "VAULT_CODE" },
        userAction: true,
        idempotencyKey: methodKey.current,
      }),
    );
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
          // Another tab has made the vault, and maybe it shows a code. "Start again" is a new request.
          vaultKey.current = newKey();
          setPart("AGAIN");
        }
      }),
    startAgain: () =>
      run(async () => {
        // This tab can be old, and another one has tested the code.
        const vault = await client.query(vaultQuery);
        if (vault.state !== "SETUP" || codeOf(vault)?.state === "ACTIVE") {
          readAgain("CHANGED");
          return;
        }
        await makeVault(true);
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
    savedId: () => methodId.current,
    goTo: (next) => {
      setFault(null);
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
