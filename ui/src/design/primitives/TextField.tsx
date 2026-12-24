import type { ReactElement } from "react";
import { Input } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Field.module.css";
import { TextInput, type TextInputProps } from "./TextInput";

/** One line of text. */
export function TextField({
  placeholder = "",
  ...props
}: TextInputProps): ReactElement {
  return (
    <TextInput {...props}>
      <Input
        className={classes(styles["input"])}
        placeholder={placeholder}
        autoComplete="off"
        spellCheck={false}
      />
    </TextInput>
  );
}
