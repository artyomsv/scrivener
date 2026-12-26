import { useEffect, useRef, useState } from "react";
import { ApiFault } from "../../api/apiError";
import type { CheckPurpose } from "../../api/generated";

export interface FreshQuestion {
  purpose: CheckPurpose;
  /** The action in words: "You want to export all your documents." */
  words: string;
  /** No recovery key is tested yet, so only the vault code can confirm. */
  onlyCode?: boolean;
}

/** One opening of the dialog. */
export interface AskedQuestion extends FreshQuestion {
  number: number;
  isOpen: boolean;
  /** The confirmation of the first opening was too old. */
  isAgain: boolean;
  onPassed: (checkId: string) => void;
  onCancel: () => void;
  /** The dialog cannot help with this fault, so the page gets it. */
  onFault: (fault: Error) => void;
}

export interface FreshCheck {
  /** For FreshCheckDialog. */
  asked: AskedQuestion | null;
  /**
   * Asks for the key, and then runs the action with the ID of the passed check. If the service says that the
   * check is too old, nothing was done, and it asks once more. An action that makes something keeps its
   * idempotency key for both. Null: the person did not confirm. Throws what the action threw.
   */
  confirm: <Result>(
    question: FreshQuestion,
    action: (checkId: string) => Promise<Result>,
  ) => Promise<{ result: Result } | null>;
}

const TOO_OLD = ["fresh_check_required", "check_expired"];

/** D-FRESH-CHECK (part 08, section 14.2) for one page. It never gets the code or the key. */
export function useFreshCheck(): FreshCheck {
  const [asked, setAsked] = useState<AskedQuestion | null>(null);
  const count = useRef(0);
  const cancel = useRef<() => void>(undefined);

  // The page can go away while the dialog is open.
  useEffect(
    () => () => {
      cancel.current?.();
    },
    [],
  );

  function ask(
    question: FreshQuestion,
    isAgain: boolean,
  ): Promise<string | null> {
    return new Promise((resolve, reject) => {
      cancel.current?.();
      count.current += 1;
      const number = count.current;
      // An answer that comes after "Cancel" finds a promise that is over, and closes nothing.
      function close(): void {
        setAsked((now) =>
          now?.number === number ? { ...now, isOpen: false } : now,
        );
      }
      function onCancel(): void {
        close();
        resolve(null);
      }
      cancel.current = onCancel;
      setAsked({
        ...question,
        number,
        isOpen: true,
        isAgain,
        onPassed: (checkId) => {
          close();
          resolve(checkId);
        },
        onCancel,
        onFault: (fault) => {
          close();
          reject(fault);
        },
      });
    });
  }

  async function attempt<Result>(
    question: FreshQuestion,
    action: (checkId: string) => Promise<Result>,
    isAgain: boolean,
  ): Promise<{ result: Result } | null> {
    const checkId = await ask(question, isAgain);
    if (checkId === null) return null;
    try {
      return { result: await action(checkId) };
    } catch (error) {
      const isTooOld =
        error instanceof ApiFault && TOO_OLD.includes(error.code);
      if (isAgain || !isTooOld) throw error;
    }
    return attempt(question, action, true);
  }

  return {
    asked,
    confirm: (question, action) => attempt(question, action, false),
  };
}
