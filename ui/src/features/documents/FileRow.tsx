import type { ReactElement } from "react";
import type { PublicLimits } from "../../api/generated";
import { classes } from "../../design/classes";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { Progress } from "../../design/primitives/Progress";
import { formatFileSize } from "../../i18n/format";
import { type TextFunction, useText } from "../../i18n/useText";
import type { PendingFile } from "../../session/pendingFiles";
import styles from "./UploadPanel.module.css";
import { percentOf, stateText } from "./uploadTexts";

export interface FileRowProps {
  each: PendingFile;
  limits: PublicLimits;
  onRemove: (id: string) => void;
  /** Opens D-DELETE for a file that the service has stored. Without it, the row has no "Delete". */
  onDelete?: ((each: PendingFile) => void) | undefined;
}

/** The way out of each state. What the service has can only be deleted there, and that is for ever: the dialog asks. */
function wayOut(
  text: TextFunction,
  { each, onRemove, onDelete }: FileRowProps,
): { words: string; label: string; go: () => void } | undefined {
  const { id, file, state } = each;
  const { name } = file;
  if (state === "SENT") {
    if (each.uploadId === undefined || onDelete === undefined) return undefined;
    return {
      words: text("action.delete"),
      label: text("documents.delete_named", { name }),
      go: () => {
        onDelete(each);
      },
    };
  }
  const isRunning = state === "SENDING";
  return {
    words: text(isRunning ? "upload.cancel" : "upload.remove"),
    label: text(isRunning ? "upload.cancel_file" : "upload.remove_file", {
      name,
    }),
    go: () => {
      onRemove(id);
    },
  };
}

/** One chosen file: its name, its state, one reason if it was refused, its size and the way out. */
export function FileRow(props: FileRowProps): ReactElement {
  const text = useText();
  const { each, limits } = props;
  const { file, state } = each;
  const { name } = file;
  const isRefused = state === "REFUSED";
  const words = stateText(text, limits, each);
  const isRunning = state === "SENDING";
  const way = wayOut(text, props);
  return (
    <li className={styles["row"]}>
      <Icon name="document" />
      <div className={styles["file"]}>
        {isRunning ? (
          <div className={styles["running"]}>
            <Progress
              label={name}
              text={words}
              value={percentOf(each)}
              max={100}
            />
          </div>
        ) : (
          <>
            <strong>{name}</strong>
            <p
              className={classes(
                styles["state"],
                isRefused && styles["refused"],
              )}
            >
              <Icon name={isRefused ? "cross" : "clock"} size="small" />
              <span>{words}</span>
            </p>
          </>
        )}
        {/* One button in all states. With a second one for "Delete", a person whose focus is on "Cancel" when the
            file is stored would be on "Close" a moment later. */}
        {way !== undefined && (
          <Button kind="quiet" size="small" label={way.label} onPress={way.go}>
            {way.words}
          </Button>
        )}
      </div>
      <span className={styles["size"]}>{formatFileSize(file.size)}</span>
    </li>
  );
}
