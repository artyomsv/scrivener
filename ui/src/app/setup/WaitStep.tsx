import { type ReactElement, type ReactNode, useState } from "react";
import { classes } from "../../design/classes";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import { useMinutesLeft } from "../unlock/useMinutesLeft";
import styles from "./SetupFrame.module.css";

export interface WaitStepProps {
  /** The moment when a new try is possible. */
  end: number;
  onOver: () => void;
  /** The words on the button of the form. */
  label: string;
  /** Stands above the bar, as in the form. */
  below?: ReactNode;
  /** Stands beside the button, as in the form. */
  children?: ReactNode;
}

/** In the place of a form after too many tries: no field, and a button that is off, as on P03. */
export function WaitStep({
  end,
  onOver,
  label,
  below,
  children,
}: WaitStepProps): ReactElement {
  const text = useText();
  const minutes = useMinutesLeft(end, onOver);
  // The notice is read aloud when it changes, so its number stays.
  const [first] = useState(minutes);
  return (
    <>
      <div className={classes(styles["body"], styles["wait"])}>
        <NoticeBar tone="danger" title={text("unlock.too_many")}>
          {text("unlock.too_many_help", { minutes: first })}
        </NoticeBar>
        {below}
      </div>
      <div className={styles["footer"]}>
        <Button
          kind="primary"
          offReason={text("unlock.possible_again", { minutes })}
        >
          {label}
        </Button>
        {children}
      </div>
    </>
  );
}
