import type { ReactElement } from "react";
import { ComboBox as AriaComboBox, Input } from "react-aria-components";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import styles from "./Field.module.css";
import { FieldButton } from "./FieldButton";
import { FieldLabel } from "./FieldLabel";
import { OptionList } from "./OptionList";
import type { TextInputProps } from "./TextInput";
import { useField } from "./useField";

export interface ComboBoxProps extends Omit<
  TextInputProps,
  "maxLength" | "readOnly"
> {
  /** Each text is there once. */
  suggestions: readonly string[];
}

/** Free text with suggestions. A person can also type a text that is not in the list. */
export function ComboBox({
  label,
  labelLang,
  suggestions,
  value,
  onChange,
  placeholder = "",
  ...field
}: ComboBoxProps): ReactElement {
  const text = useText();
  const { aria, help } = useField(field);
  return (
    <AriaComboBox
      {...aria}
      className={classes(styles["field"])}
      allowsCustomValue
      inputValue={value}
      onInputChange={onChange}
    >
      <FieldLabel label={label} labelLang={labelLang} />
      <span className={styles["inside"]}>
        <Input
          className={classes(styles["input"], styles["withButton"])}
          placeholder={placeholder}
          autoComplete="off"
          spellCheck={false}
        />
        <FieldButton icon="down" label={text("field.suggestions")} />
      </span>
      {help}
      <OptionList
        options={suggestions.map((each) => ({ value: each, label: each }))}
      />
    </AriaComboBox>
  );
}
