import type { ReactElement } from "react";
import { classes } from "../classes";
import styles from "./EmptyField.module.css";

/** An empty field with an empty source: both lines are dashed. "large" is for a whole page. */
export function EmptyField({
  large = false,
}: {
  large?: boolean;
}): ReactElement {
  return (
    <svg
      viewBox="0 0 96 96"
      className={classes(styles["field"], large && styles["large"])}
      aria-hidden="true"
    >
      <path d="M2 2H48V48H94V94H2Z" />
      <path d="M63 2H94V33H63Z" />
    </svg>
  );
}
