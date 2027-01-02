import { useQuery } from "@tanstack/react-query";
import { type ReactElement, useId, useState } from "react";
import { Button } from "../../design/primitives/Button";
import { TextField } from "../../design/primitives/TextField";
import { useSettled } from "../../features/documents/useSettled";
import { useText } from "../../i18n/useText";
import { meQuery } from "../startQueries";
import styles from "./AccountPage.module.css";
import type { Way } from "./useAccountDeletion";

export interface ConfirmDeletionProps {
  way: Way;
  isBusy: boolean;
  /** The dialog for the key is open. */
  isAsked: boolean;
  /** The request is on its way. */
  isSending: boolean;
  onDelete: (idempotencyKey: string) => void;
  onKeep: () => void;
}

/** The last step before the press. It says again what goes, when it goes, and that nobody brings it back. */
export function ConfirmDeletion({
  way,
  isBusy,
  isAsked,
  isSending,
  onDelete,
  onKeep,
}: ConfirmDeletionProps): ReactElement {
  const text = useText();
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const titleId = useId();
  const noteId = useId();
  const [typed, setTyped] = useState("");
  // One key for one opening of this form. A new opening is a new wish.
  const [idempotencyKey] = useState(() => crypto.randomUUID());
  const [shown] = useState(() => ({}));
  const isSettled = useSettled(shown);
  const word = text("account.word");
  // A phone can send "Ö" as two characters, and can add a space after a word.
  const isRight = typed.normalize("NFC").trim() === word;
  const isAtOnce = way === "KEY";
  const who = me?.email ?? me?.name;

  let note = "";
  if (isAsked) note = text("account.confirm_first");
  else if (isSending) note = text("account.sending");
  else if (!isRight) note = text("account.word_needed", { word });
  let offReasonId: string | undefined;
  if (!isRight) offReasonId = noteId;
  else if (!isSettled) offReasonId = titleId;

  return (
    <div className={styles["confirm"]}>
      <h3 id={titleId}>
        {text(isAtOnce ? "account.now_title" : "account.later_title")}
      </h3>
      <p>{text(isAtOnce ? "account.now_help" : "account.later_help")}</p>
      <p>{text("account.stays_short")}</p>
      {/* Another person can have logged in on the page of the login service. */}
      {who !== undefined && <p>{text("account.whose", { who })}</p>}
      <TextField
        label={text("account.type_word", { word })}
        value={typed}
        readOnly={isBusy}
        onChange={setTyped}
      />
      <div className={styles["buttons"]}>
        <Button
          kind="danger"
          busy={isBusy}
          offReasonId={offReasonId}
          onPress={() => {
            onDelete(idempotencyKey);
          }}
        >
          {text(isAtOnce ? "account.delete" : "account.delete_later")}
        </Button>
        {/* While the request is on its way, "Keep" would look like a cancel. */}
        <Button offReasonId={isBusy ? noteId : undefined} onPress={onKeep}>
          {text("account.keep")}
        </Button>
      </div>
      <p id={noteId} className={styles["note"]}>
        {note}
      </p>
    </div>
  );
}
