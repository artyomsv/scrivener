import type { ReactElement } from "react";
import { Button } from "../../design/primitives/Button";
import { useText } from "../../i18n/useText";
import { Inside, NotEncrypted, NotInside } from "./ExportFacts";
import styles from "./ExportPage.module.css";

export interface ReadyExportProps {
  documents: number;
  isBusy: boolean;
  isPlanning: boolean;
  onPrepare: () => void;
}

/** What is inside, what is not, the warning, and only then the button. */
export function ReadyExport({
  documents,
  isBusy,
  isPlanning,
  onPrepare,
}: ReadyExportProps): ReactElement {
  const text = useText();
  return (
    <div className={styles["columns"]}>
      <div>
        <section>
          <h3>{text("export.inside")}</h3>
          <Inside documents={documents} />
        </section>
        <section>
          <h3>{text("export.not_inside")}</h3>
          <NotInside />
        </section>
      </div>
      <div>
        <NotEncrypted />
        <div className={styles["go"]}>
          <Button kind="primary" icon="key" busy={isBusy} onPress={onPrepare}>
            {text(isPlanning ? "export.planning" : "export.prepare")}
          </Button>
          <p className={styles["small"]}>{text("export.prepare_help")}</p>
          <p className={styles["phone"]}>{text("export.phone")}</p>
        </div>
      </div>
    </div>
  );
}
