import type { ReactElement } from "react";
import { Bar } from "./Bar";

export interface ProgressProps {
  label: string;
  /** The value in words, for example "9 of 23". */
  text: string;
  value: number;
  max: number;
  /** Only when the user does the steps with a yes, for example "Values checked". */
  checkedByUser?: boolean;
}

/** How far a work is. */
export function Progress({
  label,
  text,
  value,
  max,
  checkedByUser = false,
}: ProgressProps): ReactElement {
  const percent = max === 0 ? 0 : (100 * value) / max;
  return (
    <Bar
      role="progressbar"
      label={label}
      text={text}
      now={value}
      max={max}
      parts={[{ percent, look: checkedByUser ? "checked" : "solid" }]}
    />
  );
}
