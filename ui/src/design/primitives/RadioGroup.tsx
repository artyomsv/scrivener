import type { ReactElement } from "react";
import {
  RadioGroup as AriaRadioGroup,
  RadioButton,
  RadioField,
} from "react-aria-components";
import { classes } from "../classes";
import styles from "./Choice.module.css";
import { ChoiceText } from "./ChoiceText";
import frame from "./Field.module.css";
import { FieldLabel } from "./FieldLabel";
import { useChoiceNames } from "./useChoiceNames";
import { type FieldProps, useField } from "./useField";

export interface RadioOption {
  value: string;
  label: string;
  hint?: string | undefined;
  disabled?: boolean;
}

export interface RadioGroupProps extends FieldProps {
  options: readonly RadioOption[];
  /** Null: nothing is chosen. */
  value: string | null;
  onChange: (value: string) => void;
  /** The options stand in a row, if there is room. */
  row?: boolean;
}

function RadioItem({
  value,
  label,
  hint,
  disabled = false,
}: RadioOption): ReactElement {
  const names = useChoiceNames(hint);
  return (
    <RadioField
      {...names.aria}
      className={classes(frame["field"])}
      isDisabled={disabled}
      value={value}
    >
      <RadioButton className={classes(styles["control"])}>
        <span className={styles["round"]} />
        <ChoiceText {...names} label={label} hint={hint} />
      </RadioButton>
    </RadioField>
  );
}

/** One of a few values, all visible. */
export function RadioGroup({
  label,
  labelLang,
  options,
  value,
  onChange,
  row = false,
  ...field
}: RadioGroupProps): ReactElement {
  const { aria, help } = useField(field);
  return (
    <AriaRadioGroup
      {...aria}
      className={classes(frame["field"])}
      orientation={row ? "horizontal" : "vertical"}
      value={value}
      onChange={onChange}
    >
      <FieldLabel label={label} labelLang={labelLang} />
      <div className={classes(row && styles["row"])}>
        {options.map((option) => (
          <RadioItem key={option.value} {...option} />
        ))}
      </div>
      {help}
    </AriaRadioGroup>
  );
}
