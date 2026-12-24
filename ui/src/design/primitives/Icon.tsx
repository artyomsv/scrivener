import type { ReactElement } from "react";
import { classes } from "../classes";
import styles from "./Icon.module.css";
import type { IconShape } from "./iconShape";
import { ICON_SHAPES } from "./iconShapes";

export type IconName = keyof typeof ICON_SHAPES;

export interface IconProps {
  name: IconName;
  size?: "small" | "normal" | "large";
  /** Only for an icon without a word beside it. Without a label, a screen reader passes over it. */
  label?: string;
}

export function Icon({
  name,
  size = "normal",
  label,
}: IconProps): ReactElement {
  const shapes: readonly IconShape[] = ICON_SHAPES[name];
  return (
    <svg
      viewBox="0 0 24 24"
      className={classes(styles["icon"], styles[size])}
      {...(label === undefined
        ? { "aria-hidden": true }
        : { role: "img", "aria-label": label })}
    >
      {shapes.map(({ d, solid, dash }) => (
        <path
          key={d}
          d={d}
          className={solid === true ? styles["solid"] : undefined}
          strokeDasharray={dash}
          strokeLinecap={dash === undefined ? undefined : "butt"}
        />
      ))}
    </svg>
  );
}
