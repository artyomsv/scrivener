import { type ReactElement, useEffect } from "react";
import { type ErrorFacts, errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import { Button } from "./Button";
import { Disclosure } from "./Disclosure";
import styles from "./ErrorPanel.module.css";
import { Icon } from "./Icon";
import { useAnnouncer } from "./LiveRegions";
import { StatePanel } from "./StatePanel";

export interface ErrorPanelProps {
  /** Which part is missing, for example "The list cannot be shown." */
  title: string;
  error: ErrorFacts;
  onTryAgain: () => void;
  level?: 2 | 3;
}

/** Stands in the place of the part that failed. The other parts of the page stay. */
export function ErrorPanel({
  title,
  error,
  onTryAgain,
  level,
}: ErrorPanelProps): ReactElement {
  const text = useText();
  const { announce } = useAnnouncer();
  const { sentence, details } = errorText(text, error);
  const spoken = `${title} ${sentence}`;
  useEffect(() => {
    announce(spoken, "assertive");
  }, [announce, spoken]);
  return (
    <StatePanel
      bad
      title={title}
      level={level}
      art={
        <span className={styles["plate"]}>
          <Icon name="cross" size="large" />
        </span>
      }
    >
      <p>{sentence}</p>
      <div className={styles["action"]}>
        <Button kind="primary" onPress={onTryAgain}>
          {text("action.try_again")}
        </Button>
      </div>
      {details !== null && (
        <Disclosure title={text("notice.details")}>
          <p className={styles["details"]}>{details}</p>
        </Disclosure>
      )}
    </StatePanel>
  );
}
