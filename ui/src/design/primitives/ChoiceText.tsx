import type { ReactElement } from "react";
import styles from "./Choice.module.css";

export interface ChoiceTextProps {
  label: string;
  labelLang?: string | undefined;
  hint?: string | undefined;
  labelId: string;
  hintId: string;
}

/** The words beside a box. A press on the hint works too, but the hint is not a part of the name. */
export function ChoiceText({
  label,
  labelLang,
  hint,
  labelId,
  hintId,
}: ChoiceTextProps): ReactElement {
  return (
    <span>
      <span id={labelId} lang={labelLang}>
        {label}
      </span>
      {hint !== undefined && (
        <span id={hintId} className={styles["hint"]}>
          {hint}
        </span>
      )}
    </span>
  );
}
