import { useQueryClient } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { faultOf } from "../../design/forms/refusal";
import { useText } from "../../i18n/useText";
import { keepExport } from "../../session/preparedExport";
import { type AskedQuestion, useFreshCheck } from "../freshCheck/useFreshCheck";
import { meQuery, publicConfigQuery } from "../startQueries";
import { codeOf, isLeft, startExport } from "./exportCalls";
import type { Notice } from "./ExportNotice";

export interface Preparation {
  /** For FreshCheckDialog. */
  asked: AskedQuestion | null;
  isBusy: boolean;
  /** The person has confirmed, and the service makes the list. */
  isPlanning: boolean;
  /** One press asks for one check and makes one list. */
  prepare: () => void;
}

/** Each list needs a new check (part 05, section 18.1). */
export function usePreparation(
  onNotice: (notice: Notice | null) => void,
): Preparation {
  const text = useText();
  const client = useQueryClient();
  const { asked, confirm } = useFreshCheck();
  const [isBusy, setBusy] = useState(false);
  const [isPlanning, setPlanning] = useState(false);
  /** A second press before the answer does nothing. The state would be too late for it. */
  const isRunning = useRef(false);
  const oldCheck = useRef<string>(undefined);

  /** @param isSent false: the check has failed, and its codes say nothing about a part */
  function onFault(fault: unknown, isSent: boolean): void {
    if (isLeft(fault)) return;
    const code = codeOf(fault);
    if (isSent && code === "state_conflict") onNotice({ kind: "still_runs" });
    else onNotice({ kind: "failed", fault: faultOf(fault) });
    // The flag can be off since the page was loaded. Then the page is gone.
    if (code === "not_found") {
      void client.invalidateQueries({ queryKey: publicConfigQuery.queryKey });
    }
  }

  async function work(): Promise<void> {
    // From before the check: the list must not go to a person who logs in after it.
    const loginMark = client.getQueryData(meQuery.queryKey)?.loginMark;
    let isSent = false;
    try {
      if (oldCheck.current !== undefined) {
        keepExport(await startExport(oldCheck.current), loginMark);
        return;
      }
      const done = await confirm(
        { purpose: "EXPORT", words: text("export.check_words") },
        (checkId) => {
          isSent = true;
          oldCheck.current = checkId;
          setPlanning(true);
          return startExport(checkId);
        },
      );
      // Null: the person did not confirm.
      if (done !== null) keepExport(done.result, loginMark);
    } catch (fault) {
      onFault(fault, isSent);
    } finally {
      setPlanning(false);
    }
  }

  return {
    asked,
    isBusy,
    isPlanning,
    prepare: () => {
      if (isRunning.current) return;
      isRunning.current = true;
      setBusy(true);
      onNotice(null);
      void work().finally(() => {
        isRunning.current = false;
        setBusy(false);
      });
    },
  };
}
