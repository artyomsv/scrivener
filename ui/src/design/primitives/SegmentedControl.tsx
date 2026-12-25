import type { ReactElement } from "react";
import { Button as AriaButton } from "react-aria-components";
import styles from "./SegmentedControl.module.css";

export interface Segment<Value extends string> {
  value: Value;
  label: string;
  /** The language of the label, if it is not the one of the page. */
  labelLang?: string;
}

export interface SegmentedControlProps<Value extends string> {
  /** The name of the group. It is not visible, so the labels must say enough. */
  label: string;
  segments: readonly Segment<Value>[];
  value: Value;
  onChange: (value: Value) => void;
}

/** One of two to four short choices, all in one row. A press works at once. */
export function SegmentedControl<Value extends string>({
  label,
  segments,
  value,
  onChange,
}: SegmentedControlProps<Value>): ReactElement {
  return (
    <div role="group" aria-label={label} className={styles["group"]}>
      {segments.map((segment) => (
        <AriaButton
          key={segment.value}
          aria-pressed={segment.value === value}
          className={styles["segment"] ?? ""}
          onPress={() => {
            onChange(segment.value);
          }}
        >
          <span lang={segment.labelLang}>{segment.label}</span>
        </AriaButton>
      ))}
    </div>
  );
}
