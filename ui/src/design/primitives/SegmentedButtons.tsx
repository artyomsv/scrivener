import type { ReactElement } from "react";
import { Button as AriaButton } from "react-aria-components";
import styles from "./SegmentedButtons.module.css";

export interface Segment<Value extends string> {
  value: Value;
  label: string;
  /** Only if the label is not in the language of the page. */
  lang?: string;
}

export interface SegmentedButtonsProps<Value extends string> {
  /** The name of the group for a screen reader. */
  label: string;
  value: Value;
  choices: readonly Segment<Value>[];
  onChange: (value: Value) => void;
}

/** Two to four short choices in one row. A press works at once. In a form there is RadioGroup. */
export function SegmentedButtons<Value extends string>({
  label,
  value: chosen,
  choices,
  onChange,
}: SegmentedButtonsProps<Value>): ReactElement {
  return (
    <div role="group" aria-label={label} className={styles["group"]}>
      {choices.map(({ value, label: words, lang }) => (
        <AriaButton
          key={value}
          aria-pressed={value === chosen}
          className={styles["button"] ?? ""}
          onPress={() => {
            onChange(value);
          }}
        >
          <span lang={lang}>{words}</span>
        </AriaButton>
      ))}
    </div>
  );
}
