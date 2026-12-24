import type { ReactElement } from "react";
import {
  Select as AriaSelect,
  Button,
  SelectValue,
} from "react-aria-components";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import frame from "./Field.module.css";
import { FieldLabel } from "./FieldLabel";
import { Icon } from "./Icon";
import { type Option, OptionList } from "./OptionList";
import styles from "./Select.module.css";
import { type FieldProps, useField } from "./useField";

export interface SelectProps extends FieldProps {
  options: readonly Option[];
  /** Null: nothing is chosen. */
  value: string | null;
  onChange: (value: string) => void;
}

/** One of a few values. */
export function Select({
  label,
  labelLang,
  options,
  value,
  onChange,
  ...field
}: SelectProps): ReactElement {
  const text = useText();
  const { aria, help } = useField(field);
  return (
    <AriaSelect
      {...aria}
      className={classes(frame["field"])}
      autoComplete="off"
      value={value}
      onChange={(key) => {
        if (key !== null) onChange(String(key));
      }}
    >
      <FieldLabel label={label} labelLang={labelLang} />
      <Button
        className={classes(
          frame["input"],
          styles["select"],
          aria.isInvalid && frame["invalid"],
        )}
      >
        <SelectValue className={classes(styles["value"])}>
          {({ isPlaceholder, selectedText }) =>
            isPlaceholder ? text("field.choose") : selectedText
          }
        </SelectValue>
        <Icon name="down" />
      </Button>
      {help}
      <OptionList options={options} />
    </AriaSelect>
  );
}
