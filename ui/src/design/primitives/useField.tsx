import { type ReactElement, useId } from "react";
import styles from "./Field.module.css";
import { Icon } from "./Icon";

/** What each field of a form has. */
export interface FieldProps {
  /** Always visible. A placeholder never stands for it. */
  label: string;
  /** The language of the label, if it is not the one of the page. */
  labelLang?: string | undefined;
  hint?: string | undefined;
  /** The field is wrong, and this sentence says why. */
  error?: string | undefined;
  /** For a link to this field, for example in a list of all errors. */
  id?: string | undefined;
  required?: boolean;
  disabled?: boolean;
  onBlur?: (() => void) | undefined;
}

/** What the fields of React Aria need. */
interface AriaProps {
  id: string;
  isDisabled: boolean;
  isInvalid: boolean;
  isRequired: boolean;
  validationBehavior: "aria";
  onBlur: () => void;
  "aria-describedby"?: string;
}

export interface FieldParts {
  aria: AriaProps;
  /** The error, then the hint and the counter. A screen reader reads them with the field. */
  help: ReactElement;
}

/** The part of the frame that is the same for all fields. The label is in FieldLabel. */
export function useField(
  {
    id,
    hint,
    error,
    required = false,
    disabled = false,
    onBlur,
  }: Omit<FieldProps, "label" | "labelLang">,
  counter?: string,
): FieldParts {
  const ownId = useId();
  const errorId = useId();
  const hintId = useId();
  const hasError = error !== undefined;
  const hasHint = hint !== undefined || counter !== undefined;
  // React Aria can find its own IDs, but not for a hint that comes later.
  const describedBy = [hasError && errorId, hasHint && hintId]
    .filter(Boolean)
    .join(" ");
  return {
    aria: {
      id: id ?? ownId,
      isDisabled: disabled,
      isInvalid: hasError,
      isRequired: required,
      validationBehavior: "aria",
      onBlur: () => {
        onBlur?.();
      },
      ...(describedBy === "" ? {} : { "aria-describedby": describedBy }),
    },
    help: (
      <>
        {hasError && (
          <p id={errorId} className={styles["error"]}>
            <Icon name="cross" size="small" />
            <span>{error}</span>
          </p>
        )}
        {hasHint && (
          <p id={hintId} className={styles["hint"]}>
            <span>{hint}</span>{" "}
            {counter !== undefined && (
              <span className={styles["counter"]}>{counter}</span>
            )}
          </p>
        )}
      </>
    ),
  };
}
