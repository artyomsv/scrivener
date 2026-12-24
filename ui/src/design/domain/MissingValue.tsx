import type { ReactElement } from "react";
import { MISSING } from "../../i18n/format";
import { useText } from "../../i18n/useText";

/** A dash that a screen reader reads as "no value". */
export function MissingValue(): ReactElement {
  const text = useText();
  return (
    <span role="img" aria-label={text("value.missing")}>
      {MISSING}
    </span>
  );
}
