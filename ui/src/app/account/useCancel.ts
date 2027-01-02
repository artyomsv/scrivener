import { useQueryClient } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { holdPolling } from "../../api/changes";
import { faultOf } from "../../design/forms/refusal";
import { dropDeletionEnd, keepDeletionEnd } from "../../session/returnPath";
import { tellTabs } from "../../session/tabMessages";
import { meQuery } from "../startQueries";
import {
  cancelDeletion,
  codeOf,
  isSameLogin,
  keepAccount,
  LOGIN_REQUIRED,
} from "./accountCalls";
import { askEnd, type Sent, sentNow, unknownEnd } from "./lostAnswer";
import type { Notice } from "./notices";
import { withOpenEnd } from "./openEnd";

export interface Cancel {
  isBusy: boolean;
  press: () => void;
  /** After a lost answer: reads how it ended, and sends nothing. */
  look: (sent: Sent) => void;
}

export function useCancel(onNotice: (notice: Notice | null) => void): Cancel {
  const client = useQueryClient();
  const [isBusy, setBusy] = useState(false);
  const isRunning = useRef(false);

  /** The service decides who was first, the cancel or the start of the deletion. */
  async function readEnd(sent: Sent, fault?: unknown): Promise<void> {
    // The next answer can say that the login has ended, and then the deletion can have run.
    keepDeletionEnd("UNKNOWN", sent.loginMark);
    const known = await askEnd(client, sent);
    if (known === null) return;
    const { end } = known;
    if (typeof end !== "string") onNotice(end);
    else if (end === "UNKNOWN") onNotice(unknownEnd(client, sent));
    else if (end === "PLANNED" && fault !== undefined) {
      onNotice({ kind: "not_cancelled", fault: faultOf(fault) });
    } else onNotice(null);
  }

  /** False: nothing may be sent, and the page says why. */
  async function maySend({ loginMark }: Sent): Promise<boolean> {
    try {
      if (await isSameLogin(client, loginMark)) return true;
      onNotice({ kind: "other_login" });
    } catch (fault) {
      // Any other fault: the app has gone to another page already.
      if (fault instanceof ApiFault && fault.code !== LOGIN_REQUIRED) {
        onNotice({ kind: "not_sent", fault: faultOf(fault) });
      }
    }
    return false;
  }

  async function send(): Promise<void> {
    const sent = sentNow(client, "CANCEL");
    if (!(await maySend(sent))) return;
    try {
      const account = await withOpenEnd(sent.loginMark, cancelDeletion);
      // Another person has logged in since then, and it was not their account.
      if (!(await keepAccount(client, account, sent.loginMark))) return;
      dropDeletionEnd();
      onNotice({ kind: "cancelled" });
      tellTabs("locked");
    } catch (fault) {
      if (codeOf(fault) !== LOGIN_REQUIRED) await readEnd(sent, fault);
    }
  }

  function runOnce(work: () => Promise<void>): void {
    if (isRunning.current) return;
    isRunning.current = true;
    setBusy(true);
    const goOn = holdPolling();
    void work().finally(() => {
      isRunning.current = false;
      setBusy(false);
      goOn();
      void client.invalidateQueries({ queryKey: meQuery.queryKey });
    });
  }

  return {
    isBusy,
    press: () => {
      runOnce(send);
    },
    look: (sent) => {
      runOnce(() => readEnd(sent));
    },
  };
}
