import { type ReactElement, useId } from "react";
import { classes } from "../classes";
import styles from "./Bar.module.css";

export interface BarPart {
  percent: number;
  /** "checked" is only for something that the user has checked. */
  look?: "solid" | "lines" | "checked" | undefined;
}

export interface BarProps {
  role: "meter" | "progressbar";
  label: string;
  /** The value in words. It is always visible. */
  text: string;
  now: number;
  max: number;
  parts: readonly BarPart[];
}

/** The row of words and the bar of Meter and Progress. Pages use these two. */
export function Bar({
  role,
  label,
  text,
  now,
  max,
  parts,
}: BarProps): ReactElement {
  const id = useId();
  return (
    <div className={styles["bar"]}>
      <p>
        <strong id={id}>{label}</strong>
        <span>{text}</span>
      </p>
      <div
        role={role}
        aria-labelledby={id}
        aria-valuemin={0}
        aria-valuemax={max}
        aria-valuenow={Math.min(now, max)}
        aria-valuetext={text}
        className={styles["track"]}
      >
        {parts.map(({ percent, look = "solid" }) => (
          <i
            key={look}
            className={classes(styles[look])}
            style={{ width: `${String(percent)}%` }}
          />
        ))}
      </div>
    </div>
  );
}
