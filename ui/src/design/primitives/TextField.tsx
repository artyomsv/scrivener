import type { ReactElement } from "react";
import { Input } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Field.module.css";
import { TextInput, type TextInputProps } from "./TextInput";

export interface TextFieldProps extends TextInputProps {
  /** A password app keeps a secret under this text. Else the browser offers no text later. */
  isUserName?: boolean;
}

/** One line of text. */
export function TextField({
  placeholder = "",
  isUserName = false,
  ...props
}: TextFieldProps): ReactElement {
  return (
    <TextInput {...props}>
      <Input
        className={classes(styles["input"])}
        placeholder={placeholder}
        autoComplete={isUserName ? "username" : "off"}
        {...(isUserName ? { name: "username" } : {})}
        spellCheck={false}
      />
    </TextInput>
  );
}
