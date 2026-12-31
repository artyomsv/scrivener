import { type ReactElement, useEffect, useId, useRef } from "react";
import { classes } from "../../design/classes";
import { Button } from "../../design/primitives/Button";
import { Dialog } from "../../design/primitives/Dialog";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { WorkSquares } from "../../design/primitives/WorkSquares";
import { errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import styles from "./DeleteDialog.module.css";
import { deleteWords } from "./deleteTexts";
import { type DeleteRequest, useDeletion } from "./useDeletion";

export interface DeleteDialogProps {
  /** Null: the dialog is closed. */
  request: DeleteRequest | null;
  /** @param isGone false after "Cancel" and Escape */
  onClose: (request: DeleteRequest, isGone: boolean) => void;
}

interface QuestionProps extends DeleteDialogProps {
  request: DeleteRequest;
}

function Question({ request, onClose }: QuestionProps): ReactElement {
  const text = useText();
  const linesId = useId();
  const { asked, isBusy, isSettled, mustWait, press, leave } = useDeletion(
    request,
    () => {
      onClose(request, true);
    },
    () => {
      onClose(request, false);
    },
  );
  const { seen, fault } = asked;
  const { target } = request;
  const words = seen && deleteWords(text, seen, asked.becameLast);
  // Only while the dialog still reads, or when it could not: then it has the name of the opener.
  const kind = target.kind === "document" ? "document" : "file";
  const opened =
    target.name === undefined
      ? text(`documents.delete_title_${kind}`)
      : text("documents.delete_title", { name: target.name });
  // The answer of the read comes under the finger of a person. So the button that deletes has its place
  // from the start, and "Cancel" does not move away from its own.
  const isUnread = target.kind === "unread";
  const isReading = words === null && fault === null;
  // Off, but it stands there: the words above it are the reason. They must be read first.
  const isOff = !isBusy && (isReading || !isSettled);
  const lines = useRef<HTMLDivElement>(null);
  const { round } = asked;
  useEffect(() => {
    if (round === 0) return;
    // The dialog says something new, and the focus is still on the button that deletes. A person reads
    // first: the focus goes to the heading, as when the dialog opened.
    const heading = lines.current
      ?.closest("[role=dialog]")
      ?.querySelector("h2");
    heading?.focus({ preventScroll: true });
  }, [round]);
  return (
    <Dialog
      title={words?.title ?? opened}
      isOpen
      onClose={leave}
      actions={
        <>
          {(isReading || words !== null) && (
            <span className={styles[isUnread ? "place" : "alone"]}>
              <Button
                kind="danger"
                busy={isBusy}
                offReasonId={isOff ? linesId : undefined}
                onPress={press}
              >
                {words?.button ?? text("documents.delete_only_file")}
              </Button>
            </span>
          )}
          <Button onPress={leave}>{text("action.cancel")}</Button>
        </>
      }
    >
      <div
        ref={lines}
        id={linesId}
        className={classes(styles["lines"], isUnread && styles["unread"])}
      >
        {asked.isChanged && words !== null && (
          <NoticeBar tone="warning" title={text("documents.delete_changed")}>
            {text("documents.delete_changed_help")}
          </NoticeBar>
        )}
        {fault !== null && (
          <NoticeBar tone="danger" title={errorText(text, fault).sentence}>
            {text(
              words === null
                ? "documents.delete_no_facts"
                : "documents.delete_failed_help",
            )}
          </NoticeBar>
        )}
        {words?.warning !== undefined && (
          <NoticeBar tone="warning" title={words.warning} />
        )}
        {isReading && (
          <p role="status" className={styles["reading"]}>
            <WorkSquares />
            {text("documents.delete_reading")}
          </p>
        )}
        {words?.lines.map((line) => (
          <p key={line}>{line}</p>
        ))}
        {mustWait && <p>{text("documents.delete_wait")}</p>}
      </div>
    </Dialog>
  );
}

/**
 * D-DELETE for one document or one upload (part 08, section 14.6). It names the thing and says what goes
 * for ever. What it says is what it sends: after `version_conflict` it reads again and asks again.
 */
export function DeleteDialog({
  request,
  onClose,
}: DeleteDialogProps): ReactElement | null {
  if (request === null) return null;
  return (
    <Question key={request.target.id} request={request} onClose={onClose} />
  );
}
