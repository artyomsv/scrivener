import { type ReactElement, useId } from "react";
import { Select as AriaSelect, Button } from "react-aria-components";
import { classes } from "../classes";
import frame from "./Field.module.css";
import { Icon } from "./Icon";
import { type Option, OptionList } from "./OptionList";
import styles from "./Select.module.css";
import { type FieldProps, useField } from "./useField";

export interface MultiSelectProps extends FieldProps {
  options: readonly Option[];
  values: readonly string[];
  onChange: (values: string[]) => void;
}

/** A filter with more than one value. The label and the number of chosen values are in the button. */
export function MultiSelect({
  label,
  labelLang,
  options,
  values,
  onChange,
  ...field
}: MultiSelectProps): ReactElement {
  const nameId = useId();
  const { aria, help } = useField(field);
  const isOn = values.length > 0;
  return (
    <AriaSelect
      {...aria}
      className={classes(frame["field"])}
      aria-labelledby={nameId}
      autoComplete="off"
      selectionMode="multiple"
      value={values}
      onChange={(keys) => {
        onChange(keys.map(String));
      }}
    >
      <Button
        className={classes(
          styles["filter"],
          isOn && styles["on"],
          aria.isInvalid && styles["invalid"],
        )}
        // Else the name also has the ID of a SelectValue, which is not here.
        aria-labelledby={nameId}
      >
        <span id={nameId} lang={labelLang}>
          {isOn ? `${label} (${String(values.length)})` : label}
        </span>
        <Icon name="down" size="small" />
      </Button>
      {help}
      <OptionList options={options} multiple />
    </AriaSelect>
  );
}
