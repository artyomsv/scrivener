import type { ReactElement } from "react";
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
  const { asked, isBusy, press } = useDeletion(request, () => {
    onClose(request, true);
  });
  const { seen, fault } = asked;
  const { target } = request;
  const words = seen && deleteWords(text, seen, asked.becameLast);
  // Only while the dialog still reads, or when it could not: then it has the name of the opener.
  const kind = target.kind === "document" ? "document" : "file";
  const opened =
    target.name === undefined
      ? text(`documents.delete_title_${kind}`)
      : text("documents.delete_title", { name: target.name });
  const cancel = (): void => {
    onClose(request, false);
  };
  return (
    <Dialog
      title={words?.title ?? opened}
      isOpen
      onClose={cancel}
      step={asked.round}
      actions={
        <>
          {words !== null && (
            <Button kind="danger" busy={isBusy} onPress={press}>
              {words.button}
            </Button>
          )}
          <Button onPress={cancel}>{text("action.cancel")}</Button>
        </>
      }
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
      {words === null && fault === null && (
        <p role="status" className={styles["reading"]}>
          <WorkSquares />
          {text("documents.delete_reading")}
        </p>
      )}
      {words?.lines.map((line) => (
        <p key={line}>{line}</p>
      ))}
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
