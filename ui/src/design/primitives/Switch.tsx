import type { ReactElement } from "react";
import { SwitchButton, SwitchField } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Choice.module.css";
import { ChoiceText } from "./ChoiceText";
import frame from "./Field.module.css";
import { useChoiceNames } from "./useChoiceNames";
import type { FieldProps } from "./useField";

export interface SwitchProps extends Pick<
  FieldProps,
  "label" | "labelLang" | "hint" | "disabled"
> {
  on: boolean;
  onChange: (on: boolean) => void;
}

/** Works at once, without "Save". So it has no error of its own. */
export function Switch({
  label,
  labelLang,
  hint,
  disabled = false,
  on,
  onChange,
}: SwitchProps): ReactElement {
  const names = useChoiceNames(hint);
  return (
    <SwitchField
      {...names.aria}
      className={classes(frame["field"])}
      isDisabled={disabled}
      isSelected={on}
      onChange={onChange}
    >
      <SwitchButton className={classes(styles["control"], styles["toggle"])}>
        <span className={styles["track"]} />
        <ChoiceText
          {...names}
          label={label}
          labelLang={labelLang}
          hint={hint}
        />
      </SwitchButton>
    </SwitchField>
  );
}
