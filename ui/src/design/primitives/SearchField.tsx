import type { ReactElement } from "react";
import { SearchField as AriaSearchField, Input } from "react-aria-components";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import styles from "./Field.module.css";
import { FieldButton } from "./FieldButton";
import { FieldLabel } from "./FieldLabel";
import { Icon } from "./Icon";
import type { TextInputProps } from "./TextInput";
import { useField } from "./useField";

export interface SearchFieldProps extends Omit<
  TextInputProps,
  "maxLength" | "readOnly"
> {
  /** Enter. Without it, Enter sends the form around the field. */
  onSubmit?: ((value: string) => void) | undefined;
}

/** Escape or the button at the end clears it. */
export function SearchField({
  label,
  labelLang,
  value,
  onChange,
  placeholder = "",
  onSubmit,
  ...field
}: SearchFieldProps): ReactElement {
  const text = useText();
  const { aria, help } = useField(field);
  return (
    <AriaSearchField
      {...aria}
      className={classes(styles["field"])}
      value={value}
      onChange={onChange}
      {...(onSubmit === undefined ? {} : { onSubmit })}
    >
      <FieldLabel label={label} labelLang={labelLang} />
      <span className={styles["inside"]}>
        <span className={styles["icon"]}>
          <Icon name="search" />
        </span>
        <Input
          className={classes(
            styles["input"],
            styles["withIcon"],
            styles["withButton"],
          )}
          placeholder={placeholder}
          autoComplete="off"
          spellCheck={false}
        />
        {value !== "" && (
          <FieldButton icon="cross" label={text("field.clear_search")} />
        )}
      </span>
      {help}
    </AriaSearchField>
  );
}
