import type { ReactElement } from "react";
import { Switch as AriaSwitch } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Choice.module.css";
import { ChoiceText } from "./ChoiceText";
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
    <AriaSwitch
      {...names.aria}
      className={classes(styles["control"], styles["toggle"])}
      isDisabled={disabled}
      isSelected={on}
      onChange={onChange}
    >
      <span className={styles["track"]} />
      <ChoiceText {...names} label={label} labelLang={labelLang} hint={hint} />
    </AriaSwitch>
  );
}
