import type { ReactElement } from "react";
import { Bar, type BarPart } from "./Bar";

export interface MeterProps {
  label: string;
  /** The value in words, for example "used CHF 0.01, reserved CHF 0.01". */
  text: string;
  /** The parts of the bar, from the left. Each look is there max once. */
  parts: readonly BarPart[];
}

/** An amount of something that has a limit. For work that goes on there is Progress. */
export function Meter({ label, text, parts }: MeterProps): ReactElement {
  const now = parts.reduce((sum, { percent }) => sum + percent, 0);
  return (
    <Bar
      role="meter"
      label={label}
      text={text}
      now={Math.round(now)}
      max={100}
      parts={parts}
    />
  );
}
