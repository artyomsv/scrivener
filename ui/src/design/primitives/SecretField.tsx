import type { ReactElement, RefObject } from "react";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import { Button } from "./Button";
import styles from "./Field.module.css";
import { type FieldProps, useField } from "./useField";

export interface SecretFieldProps extends Omit<
  FieldProps,
  "labelLang" | "required"
> {
  /** The owner reads and empties the field. This component never reads it. */
  inputRef: RefObject<HTMLInputElement | null>;
  autoComplete: "new-password" | "current-password";
  readOnly?: boolean;
  /** The page starts with the focus here, and not on its heading. */
  isPageStart?: boolean;
  /** The page shows the same text above the field, so the field needs no button. */
  hasButton?: boolean;
  isShown: boolean;
  onShow: (isShown: boolean) => void;
  /** The full names of the button. They hold its words, "Show" and "Hide". */
  showLabel: string;
  hideLabel: string;
  /** The person changed the text. */
  onEdit?: (() => void) | undefined;
}

/**
 * A field for a secret text. It is no field of React Aria, and it has no "value": both would keep the
 * text in the state of React, and React would write it into the attribute "value". It has no "name", so
 * a submit without our script sends nothing of it.
 */
export function SecretField({
  label,
  inputRef,
  autoComplete,
  readOnly = false,
  isPageStart = false,
  hasButton = true,
  isShown,
  onShow,
  showLabel,
  hideLabel,
  onEdit,
  ...field
}: SecretFieldProps): ReactElement {
  const text = useText();
  const { aria, help } = useField(field);
  return (
    <div className={styles["field"]}>
      <label className={styles["label"]} htmlFor={aria.id}>
        {label}
      </label>
      <span className={hasButton ? styles["withShow"] : undefined}>
        <input
          ref={inputRef}
          id={aria.id}
          className={classes(styles["input"], styles["secret"])}
          type={isShown ? "text" : "password"}
          autoComplete={autoComplete}
          autoCapitalize="characters"
          spellCheck={false}
          readOnly={readOnly}
          data-page-start={isPageStart ? "" : undefined}
          disabled={aria.isDisabled}
          aria-invalid={aria.isInvalid}
          aria-describedby={aria["aria-describedby"]}
          onBlur={aria.onBlur}
          onInput={onEdit}
        />
        {hasButton && (
          <Button
            label={isShown ? hideLabel : showLabel}
            onPress={() => {
              onShow(!isShown);
            }}
          >
            {isShown ? text("action.hide") : text("action.show")}
          </Button>
        )}
      </span>
      {help}
    </div>
  );
}
