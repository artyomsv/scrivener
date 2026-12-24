import type { ReactElement } from "react";
import { Label } from "react-aria-components";
import styles from "./Field.module.css";
import type { FieldProps } from "./useField";

/** Stands above its field. React Aria joins both. */
export function FieldLabel({
  label,
  labelLang,
}: Pick<FieldProps, "label" | "labelLang">): ReactElement {
  return (
    <Label className={styles["label"]} lang={labelLang}>
      {label}
    </Label>
  );
}
