import type { ReactElement } from "react";
import { Button } from "../../design/primitives/Button";
import { Icon, type IconName } from "../../design/primitives/Icon";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import { factsOf } from "./checkStep";
import styles from "./SetupPage.module.css";

export interface ShowButtonProps {
  work: { isBusy: boolean; fault: unknown };
  label: string;
  /** The notice after a fault, for example "No code was made." */
  noneMade: string;
  /** What stands in the place of the code or the key. */
  empty?: { icon: IconName; words: string };
  onPress: () => void;
}

/** The place of a code or a key before it is there: the button, and what the last try said. */
export function ShowButton({
  work: { isBusy, fault },
  label,
  noneMade,
  empty,
  onPress,
}: ShowButtonProps): ReactElement {
  const text = useText();
  return (
    <div className={styles["hidden"]}>
      {empty !== undefined && (
        <>
          <Icon name={empty.icon} size="large" />
          <p>{empty.words}</p>
        </>
      )}
      <Button kind="primary" busy={isBusy} onPress={onPress}>
        {label}
      </Button>
      {fault !== null && (
        <NoticeBar tone="danger" title={noneMade}>
          {errorText(text, factsOf(fault)).sentence}
        </NoticeBar>
      )}
    </div>
  );
}
