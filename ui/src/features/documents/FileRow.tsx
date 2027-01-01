import type { ReactElement } from "react";
import type { PublicLimits } from "../../api/generated";
import { classes } from "../../design/classes";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { Progress } from "../../design/primitives/Progress";
import { formatFileSize } from "../../i18n/format";
import { useText } from "../../i18n/useText";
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

/** One chosen file: its name, its state, one reason if it was refused, its size and the way out. */
export function FileRow({
  each,
  limits,
  onRemove,
  onDelete,
}: FileRowProps): ReactElement {
  const text = useText();
  const { id, file, state } = each;
  const { name } = file;
  const isRefused = state === "REFUSED";
  const words = stateText(text, limits, each);
  const isRunning = state === "SENDING";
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
        {/* What the service has can only be deleted there, and that is for ever: the dialog asks. */}
        {state === "SENT" && each.uploadId !== undefined && onDelete && (
          <Button
            kind="quiet"
            size="small"
            label={text("documents.delete_named", { name })}
            onPress={() => {
              onDelete(each);
            }}
          >
            {text("action.delete")}
          </Button>
        )}
        {state !== "SENT" && (
          <Button
            kind="quiet"
            size="small"
            label={text(
              isRunning ? "upload.cancel_file" : "upload.remove_file",
              {
                name,
              },
            )}
            onPress={() => {
              onRemove(id);
            }}
          >
            {text(isRunning ? "upload.cancel" : "upload.remove")}
          </Button>
        )}
      </div>
      <span className={styles["size"]}>{formatFileSize(file.size)}</span>
    </li>
  );
}
