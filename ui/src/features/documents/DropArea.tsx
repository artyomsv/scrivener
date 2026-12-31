import type { ReactElement } from "react";
import { DropZone, FileTrigger } from "react-aria-components";
import type { PublicLimits } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { useText } from "../../i18n/useText";
import { openPeriod } from "../../session/openPeriod";
import styles from "./UploadPanel.module.css";
import { megabytesOf } from "./uploadTexts";

const PHOTOS = ["image/jpeg", "image/png"];

export interface DropAreaProps {
  limits: PublicLimits;
  onChoose: (files: readonly File[]) => void;
  /** A drop without a file, for example of a folder. */
  onNothing: () => void;
}

/** The buttons do the same as a drop, so nobody must drag. */
export function DropArea({
  limits,
  onChoose,
  onNothing,
}: DropAreaProps): ReactElement {
  const text = useText();
  function take(files: FileList | null): void {
    // An array, because the browser empties the list for the next choice.
    if (files !== null && files.length > 0) onChoose([...files]);
  }
  return (
    <DropZone
      className={styles["drop"] ?? ""}
      aria-label={text("upload.drop")}
      onDrop={({ items }) => {
        // A folder is no file, and nothing says what is in it.
        const files = items.flatMap((item) =>
          item.kind === "file" ? [item.getFile()] : [],
        );
        // Without a word, the person would wait for files that never come.
        if (files.length === 0) {
          onNothing();
          return;
        }
        // The browser gives the files later. A lock during this wait must be seen too: another person can
        // have unlocked in another tab since then.
        // PLANTED FAULT 7: the number of the open period is read after the wait.
        void Promise.all(files).then((dropped) => {
          const { number } = openPeriod();
          if (openPeriod().number === number) onChoose(dropped);
        });
      }}
    >
      <h3>{text("upload.drop")}</h3>
      <p>
        {text("upload.limits", {
          megabytes: megabytesOf(limits),
          pages: limits.filePages,
          files: limits.filesPerUpload,
        })}
      </p>
      <div className={styles["buttons"]}>
        {/* No list of types: a person who chooses a HEIC photo gets the reason. */}
        <FileTrigger allowsMultiple onSelect={take}>
          <Button kind="primary" icon="add">
            {text("upload.choose")}
          </Button>
        </FileTrigger>
        <div className={styles["photo"]}>
          <FileTrigger
            acceptedFileTypes={PHOTOS}
            defaultCamera="environment"
            onSelect={take}
          >
            <Button icon="photo">{text("upload.photo")}</Button>
          </FileTrigger>
        </div>
      </div>
      <p className={styles["photo"]}>{text("upload.photo_hint")}</p>
    </DropZone>
  );
}
