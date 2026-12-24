import type { ReactElement } from "react";
import { CheckboxButton, CheckboxField } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Choice.module.css";
import { ChoiceText } from "./ChoiceText";
import frame from "./Field.module.css";
import { useChoiceNames } from "./useChoiceNames";
import { type FieldProps, useField } from "./useField";

export interface CheckboxProps extends FieldProps {
  checked: boolean;
  onChange: (checked: boolean) => void;
  /** "yes": a person agrees or confirms, orange. "pick": the tick only selects something, ink. */
  kind?: "yes" | "pick";
  /** Some of the things that this box stands for are selected. */
  indeterminate?: boolean;
}

export function Checkbox({
  label,
  labelLang,
  hint,
  checked,
  onChange,
  kind = "yes",
  indeterminate = false,
  ...field
}: CheckboxProps): ReactElement {
  // The hint stands beside the box, so only the error is below it.
  const { aria, help } = useField(field);
  const names = useChoiceNames(hint, aria["aria-describedby"]);
  return (
    <CheckboxField
      {...aria}
      {...names.aria}
      className={classes(frame["field"])}
      isIndeterminate={indeterminate}
      isSelected={checked}
      onChange={onChange}
    >
      <CheckboxButton className={classes(styles["control"])}>
        <span className={classes(styles["box"], styles[kind])} />
        <ChoiceText
          {...names}
          label={label}
          labelLang={labelLang}
          hint={hint}
        />
      </CheckboxButton>
      {help}
    </CheckboxField>
  );
}
