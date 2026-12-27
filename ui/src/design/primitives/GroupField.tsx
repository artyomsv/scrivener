import type {
  ClipboardEvent,
  CompositionEvent,
  InputEventHandler,
  KeyboardEvent,
  ReactElement,
} from "react";
import { classes } from "../classes";
import styles from "./Field.module.css";

export interface GroupFieldProps {
  id: string;
  /** Always visible, for example "Group 1". */
  label: string;
  /** For a screen reader. It holds the label, for example "Group 1 of 9". */
  name: string;
  maxLength: number;
  isInvalid: boolean;
  disabled: boolean;
  /** The IDs of the error and the hint. */
  describedBy?: string | undefined;
  onInput: InputEventHandler<HTMLInputElement>;
  /** A phone keyboard has finished a word. */
  onCompositionEnd: (event: CompositionEvent<HTMLInputElement>) => void;
  onPaste: (event: ClipboardEvent<HTMLInputElement>) => void;
  onKeyDown: (event: KeyboardEvent<HTMLInputElement>) => void;
}

/** One group of a secret text. As in SecretField, only the owner reads the field, and it has no "name". */
export function GroupField({
  id,
  label,
  name,
  maxLength,
  isInvalid,
  disabled,
  describedBy,
  ...events
}: GroupFieldProps): ReactElement {
  return (
    <div className={styles["field"]}>
      <label className={styles["label"]} htmlFor={id}>
        {label}
      </label>
      <input
        id={id}
        className={classes(styles["input"], styles["secret"], styles["group"])}
        type="text"
        aria-label={name}
        aria-invalid={isInvalid}
        aria-describedby={describedBy}
        maxLength={maxLength}
        autoComplete="off"
        autoCapitalize="characters"
        autoCorrect="off"
        spellCheck={false}
        disabled={disabled}
        {...events}
      />
    </div>
  );
}
