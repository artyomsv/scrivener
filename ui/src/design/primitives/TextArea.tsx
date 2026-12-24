import type { ReactElement } from "react";
import { TextArea as AriaTextArea } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Field.module.css";
import { TextInput, type TextInputProps } from "./TextInput";

/** Some lines of text. A person can make it higher. */
export function TextArea({
  placeholder = "",
  ...props
}: TextInputProps): ReactElement {
  return (
    <TextInput {...props}>
      <AriaTextArea
        className={classes(styles["input"], styles["area"])}
        placeholder={placeholder}
        autoComplete="off"
        spellCheck={false}
      />
    </TextInput>
  );
}
