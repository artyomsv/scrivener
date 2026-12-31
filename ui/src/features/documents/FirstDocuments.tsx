import type { ReactElement } from "react";
import type { PublicLimits } from "../../api/generated";
import { useText } from "../../i18n/useText";
import styles from "./DocumentList.module.css";
import { DropArea } from "./DropArea";
import type { Choice } from "./UploadPanel";

export interface FirstDocumentsProps {
  limits: PublicLimits;
  choice: Choice;
  /** The chosen files are shown in the upload panel. */
  onChosen: () => void;
}

/** The empty state of P05: why it is empty, the hint about earlier years (FR-33), and the way to add files. */
export function FirstDocuments({
  limits,
  choice,
  onChosen,
}: FirstDocumentsProps): ReactElement {
  const text = useText();
  return (
    <section className={styles["first"]}>
      <h2>{text("documents.empty")}</h2>
      <p>{text("documents.empty_help")}</p>
      <div className={styles["area"]}>
        <DropArea
          limits={limits}
          onChoose={(files) => {
            onChosen();
            choice.choose(files);
          }}
          onNothing={() => {
            onChosen();
            choice.onNothing();
          }}
        />
      </div>
    </section>
  );
}
