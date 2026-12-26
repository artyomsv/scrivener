import type { ReactElement, ReactNode } from "react";
import { classes } from "../../design/classes";
import { useWaitParts, type WaitProps } from "../unlock/useWaitParts";
import styles from "./SetupFrame.module.css";

export interface WaitStepProps extends WaitProps {
  /** Stands above the bar, as in the form. */
  below?: ReactNode;
  /** Stands beside the button, as in the form. */
  children?: ReactNode;
}

/** In the place of a form of P02 after too many tries. */
export function WaitStep({
  below,
  children,
  ...wait
}: WaitStepProps): ReactElement {
  const { notice, button } = useWaitParts(wait);
  return (
    <>
      <div className={classes(styles["body"], styles["wait"])}>
        {notice}
        {below}
      </div>
      <div className={styles["footer"]}>
        {button}
        {children}
      </div>
    </>
  );
}
