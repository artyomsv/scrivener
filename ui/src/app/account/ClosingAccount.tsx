import { useQueryClient } from "@tanstack/react-query";
import { type ReactElement, useEffect, useId, useRef, useState } from "react";
import { holdPolling } from "../../api/changes";
import type { AccountDeletion, AccountView } from "../../api/generated";
import { faultOf } from "../../design/forms/refusal";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { WorkSquares } from "../../design/primitives/WorkSquares";
import { useSettled } from "../../features/documents/useSettled";
import { formatDay, formatTime } from "../../i18n/format";
import { useText } from "../../i18n/useText";
import { dropDeletionEnd, keepDeletionEnd } from "../../session/returnPath";
import { tellTabs } from "../../session/tabMessages";
import { meQuery } from "../startQueries";
import {
  cancelDeletion,
  codeOf,
  isSameLogin,
  keepAccount,
  LOGIN_REQUIRED,
  readAccount,
} from "./accountCalls";
import { AccountNotice } from "./AccountNotice";
import styles from "./AccountPage.module.css";
import type { Notice } from "./notices";
import { withOpenEnd } from "./openEnd";

interface Cancel {
  isBusy: boolean;
  press: () => void;
  /** After a lost answer: reads how it ended, and sends nothing. */
  look: () => void;
}

function useCancel(onNotice: (notice: Notice | null) => void): Cancel {
  const client = useQueryClient();
  const [isBusy, setBusy] = useState(false);
  const isRunning = useRef(false);

  async function take(account: AccountView): Promise<void> {
    dropDeletionEnd();
    await keepAccount(client, account);
    onNotice({ kind: "cancelled" });
    // The other tabs stand on this page too. They ask the service again, and it says where they can go.
    tellTabs("locked");
  }

  /** The service decides who was first, the cancel or the start of the deletion. */
  async function readEnd(fault?: unknown): Promise<void> {
    // The next answer can say that the login has ended, and then the deletion can have run.
    keepDeletionEnd("UNKNOWN");
    const account = await readAccount(client);
    if (account === null) return;
    if (account === undefined) onNotice({ kind: "unknown", step: "CANCEL" });
    else if (account.state === "ACTIVE") await take(account);
    else if (account.deletion?.state !== "PLANNED") {
      keepDeletionEnd("RUNS");
      onNotice({ kind: "too_late" });
    } else {
      dropDeletionEnd();
      onNotice(
        fault === undefined
          ? null
          : { kind: "not_cancelled", fault: faultOf(fault) },
      );
    }
  }

  async function send(): Promise<void> {
    try {
      if (!(await isSameLogin(client))) {
        await readAccount(client);
        onNotice({ kind: "other_login" });
        return;
      }
      await take(await withOpenEnd(cancelDeletion));
    } catch (fault) {
      if (codeOf(fault) !== LOGIN_REQUIRED) await readEnd(fault);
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
    look: () => {
      runOnce(() => readEnd());
    },
  };
}

function Waiting({
  dueAt,
  cancel,
}: {
  dueAt: string;
  cancel: Cancel;
}): ReactElement {
  const text = useText();
  const titleId = useId();
  // The button can come under the finger that has just pressed "Delete".
  const [shown] = useState(() => ({}));
  const isSettled = useSettled(shown);
  return (
    <>
      <p className={styles["word"]}>
        <Icon name="clock" />
        {text("account.cancel_until", { time: formatTime(dueAt) })}
      </p>
      <h2 id={titleId} tabIndex={-1}>
        {text("account.deleted_on", { day: formatDay(dueAt) })}
      </h2>
      <p>{text("account.change_mind")}</p>
      <p>{text("account.after_restore")}</p>
      <Button
        kind="primary"
        busy={cancel.isBusy}
        offReasonId={isSettled ? undefined : titleId}
        onPress={cancel.press}
      >
        {text("account.cancel")}
      </Button>
    </>
  );
}

/** Nothing here can stop it, so there is no button. */
function Running(): ReactElement {
  const text = useText();
  return (
    <>
      <p className={styles["word"]}>
        <WorkSquares />
        {text("account.runs")}
      </p>
      <h2 tabIndex={-1}>{text("account.runs_title")}</h2>
      <p>{text("account.runs_help")}</p>
      <p className={styles["muted"]}>{text("account.can_close")}</p>
    </>
  );
}

/** The account waits for its deletion, or the deletion runs. */
export function ClosingAccount({
  deletion,
  notice,
  onNotice,
}: {
  deletion: AccountDeletion | undefined;
  notice: Notice | null;
  onNotice: (notice: Notice | null) => void;
}): ReactElement {
  const text = useText();
  const cancel = useCancel(onNotice);
  const isPlanned = deletion?.state === "PLANNED";
  useEffect(() => {
    // The service has said how a deletion ended whose answer was lost. At its end the login ends too, and then
    // the welcome page must say why.
    if (isPlanned) dropDeletionEnd();
    else keepDeletionEnd("RUNS");
  }, [isPlanned]);
  return (
    <div className={styles["closing"]}>
      <h1>{text("page.account.title")}</h1>
      <div className={styles["sheet"]}>
        <AccountNotice
          notice={notice}
          onLook={cancel.look}
          isLooking={cancel.isBusy}
        />
        <section className={styles["paper"]} data-closing>
          {deletion?.state === "PLANNED" ? (
            <Waiting dueAt={deletion.dueAt} cancel={cancel} />
          ) : (
            <Running />
          )}
        </section>
      </div>
    </div>
  );
}
