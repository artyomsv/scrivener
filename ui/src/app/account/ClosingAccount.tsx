import { type ReactElement, useEffect, useId, useState } from "react";
import type { AccountDeletion, Me } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { WorkSquares } from "../../design/primitives/WorkSquares";
import { useSettled } from "../../features/documents/useSettled";
import { formatDay, formatTime } from "../../i18n/format";
import { useText } from "../../i18n/useText";
import { dropDeletionEnd, keepDeletionEnd } from "../../session/returnPath";
import { AccountNotice } from "./AccountNotice";
import styles from "./AccountPage.module.css";
import type { Notice } from "./notices";
import { type Cancel, useCancel } from "./useCancel";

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
  me,
  notice,
  onNotice,
}: {
  deletion: AccountDeletion | undefined;
  me: Me | undefined;
  notice: Notice | null;
  onNotice: (notice: Notice | null) => void;
}): ReactElement {
  const text = useText();
  const cancel = useCancel(onNotice);
  const isPlanned = deletion?.state === "PLANNED";
  // The service has said how a deletion ended whose answer was lost.
  useEffect(() => {
    if (isPlanned) dropDeletionEnd();
  }, [isPlanned]);
  // At its end the login ends too, and then the welcome page must say why. An older answer about the login can
  // drop this note, and the next state of the login brings it back.
  const loginMark = me?.loginMark;
  const appState = me?.appState;
  useEffect(() => {
    if (!isPlanned) keepDeletionEnd("RUNS", loginMark);
  }, [isPlanned, loginMark, appState]);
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
