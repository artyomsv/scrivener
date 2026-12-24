import type { ReactElement } from "react";
import styles from "./WorkSquares.module.css";

/** Three squares that say "this runs". The word beside them says what runs. */
export function WorkSquares(): ReactElement {
  return (
    <span className={styles["squares"]} aria-hidden="true">
      <i />
      <i />
      <i />
    </span>
  );
}
