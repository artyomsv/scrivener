import type { ReactElement } from "react";
import { TextField as AriaTextField } from "react-aria-components";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import styles from "./Field.module.css";
import { FieldLabel } from "./FieldLabel";
import { type FieldProps, useField } from "./useField";

export interface TextInputProps extends FieldProps {
  value: string;
  onChange: (value: string) => void;
  /** An example. It is gone as soon as a person types, so it never holds needed information. */
  placeholder?: string | undefined;
  readOnly?: boolean;
  /** Shows a counter. A longer text stays in the field, and the form gives the error. */
  maxLength?: number | undefined;
}

export interface TextInputFrameProps extends Omit<
  TextInputProps,
  "placeholder"
> {
  /** The Input or the TextArea of React Aria. */
  children: ReactElement;
}

/** The common part of TextField and TextArea. */
export function TextInput({
  label,
  labelLang,
  value,
  onChange,
  readOnly = false,
  maxLength,
  children,
  ...field
}: TextInputFrameProps): ReactElement {
  const text = useText();
  const { aria, help } = useField(
    field,
    maxLength === undefined
      ? undefined
      : text("field.counter", { count: value.length, max: maxLength }),
  );
  return (
    <AriaTextField
      {...aria}
      className={classes(styles["field"])}
      isReadOnly={readOnly}
      value={value}
      onChange={onChange}
    >
      <FieldLabel label={label} labelLang={labelLang} />
      {children}
      {help}
    </AriaTextField>
  );
}
