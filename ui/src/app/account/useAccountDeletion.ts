import { CancelledError, useQueryClient } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { holdPolling } from "../../api/changes";
import type { AccountView } from "../../api/generated";
import { faultOf, isStopped } from "../../design/forms/refusal";
import { useText } from "../../i18n/useText";
import { lockPage } from "../../session/lockPage";
import { keepDeletionEnd } from "../../session/returnPath";
import { type AskedQuestion, useFreshCheck } from "../freshCheck/useFreshCheck";
import { logOut } from "../logOut";
import { meQuery, publicConfigQuery } from "../startQueries";
import {
  askForDeletion,
  codeOf,
  isLost,
  isSameLogin,
  keepAccount,
} from "./accountCalls";
import { askEnd, type Sent, sentNow, unknownEnd } from "./lostAnswer";
import type { Notice } from "./notices";
import { withOpenEnd } from "./openEnd";

/** "KEY": a key of the vault confirms, and the account goes at once. "LOGIN": a new login, and 7 days. */
export type Way = "KEY" | "LOGIN";

/** The app has gone to another page already (api/reactions.ts). */
const LEFT = ["login_required", "vault_locked", "vault_setup_incomplete"];

/** The account is closing already, for example because of another tab. */
const CLOSING = ["account_closing", "state_conflict"];

export interface DeletionWork {
  /** For FreshCheckDialog. */
  asked: AskedQuestion | null;
  isBusy: boolean;
  /** The request is on its way. Before that, the person confirms in the dialog. */
  isSending: boolean;
  /** One press sends one request. The key belongs to one opening of the form. */
  press: (way: Way, idempotencyKey: string) => void;
  /** After a lost answer: reads how it ended, and sends nothing. */
  look: (sent: Sent) => void;
}

/** @param onNotice also works after the form is gone, because a lock can take it away */
export function useAccountDeletion(
  onNotice: (notice: Notice | null) => void,
): DeletionWork {
  const text = useText();
  const client = useQueryClient();
  const { asked, confirm } = useFreshCheck();
  const [isBusy, setBusy] = useState(false);
  const [isSending, setSending] = useState(false);
  /** A second press before the answer does nothing. The state would be too late for it. */
  const isRunning = useRef(false);
  const lastWay = useRef<Way>("LOGIN");

  /** The account is closing. */
  async function finish(account: AccountView, sent: Sent): Promise<void> {
    onNotice(null);
    // Another person has logged in since then. Their login and their page stay.
    if (!(await keepAccount(client, account, sent.loginMark))) return;
    if (lastWay.current === "KEY" && account.deletion?.state === "RUNNING") {
      logOut(client, "ACCOUNT_DELETED");
      return;
    }
    // The service has ended all sessions of the vault. What this page holds of it goes too, and the
    // other tabs hear of it.
    lockPage(client, "USER_LOCK", { state: "DONE" });
    void client.invalidateQueries({ queryKey: meQuery.queryKey });
  }

  async function readEnd(sent: Sent): Promise<void> {
    const known = await askEnd(client, sent);
    if (known === null) return;
    const { end, account } = known;
    if (typeof end !== "string") onNotice(end);
    else if (end === "UNKNOWN") onNotice(unknownEnd(client, sent));
    else if (end === "CLOSING" && account !== undefined)
      await finish(account, sent);
    else onNotice(null);
  }

  async function onFault(
    fault: unknown,
    sent: Sent,
    isSent: boolean,
  ): Promise<void> {
    const code = codeOf(fault);
    if (LEFT.includes(code)) return;
    if (code === "fresh_login_required") onNotice({ kind: "fresh_login" });
    else if (CLOSING.includes(code) || (isSent && isLost(fault))) {
      // Another tab can have asked for it, and then the next answer can be that the login has ended.
      if (CLOSING.includes(code)) keepDeletionEnd("UNKNOWN", sent.loginMark);
      await readEnd(sent);
    }
    // A lock has taken the dialog away, or the login has ended, and nothing was sent.
    else if (isStopped(fault) || fault instanceof CancelledError) return;
    else if (isLost(fault)) {
      onNotice({ kind: "not_sent", fault: faultOf(fault) });
    } else {
      onNotice({ kind: "refused", fault: faultOf(fault) });
      // The flag can be off since the page was loaded.
      if (code === "not_found") {
        void client.invalidateQueries({ queryKey: publicConfigQuery.queryKey });
      }
    }
  }

  async function send(way: Way, idempotencyKey: string): Promise<void> {
    lastWay.current = way;
    const sent = sentNow(client, "DELETION");
    // A poll that sees the closing account would lock the page and stop our own call.
    const holds: (() => void)[] = [];
    function ask(checkId?: string): Promise<AccountView> {
      holds.push(holdPolling());
      setSending(true);
      // Without a check, the account and its login stay for 7 days. A new login then shows how it ended.
      if (checkId === undefined) return askForDeletion(idempotencyKey);
      return withOpenEnd(sent.loginMark, () =>
        askForDeletion(idempotencyKey, checkId),
      );
    }
    try {
      if (!(await isSameLogin(client, sent.loginMark))) {
        onNotice({ kind: "other_login" });
        return;
      }
      const done =
        way === "LOGIN"
          ? { result: await ask() }
          : await confirm(
              { purpose: "DELETE_ACCOUNT", words: text("account.check_words") },
              ask,
            );
      // Null: the person did not confirm.
      if (done !== null) await finish(done.result, sent);
    } catch (fault) {
      await onFault(fault, sent, holds.length > 0);
    } finally {
      for (const goOn of holds) goOn();
      setSending(false);
    }
  }

  function runOnce(work: () => Promise<void>): void {
    if (isRunning.current) return;
    isRunning.current = true;
    setBusy(true);
    void work().finally(() => {
      isRunning.current = false;
      setBusy(false);
    });
  }

  return {
    asked,
    isBusy,
    isSending,
    press: (way, idempotencyKey) => {
      runOnce(() => {
        onNotice(null);
        return send(way, idempotencyKey);
      });
    },
    look: (sent) => {
      runOnce(() => readEnd(sent));
    },
  };
}
