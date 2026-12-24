import type { ReactElement } from "react";
import { formatDate } from "../../i18n/format";
import { MissingValue } from "./MissingValue";

export interface DateTextProps {
  /** For example "1970-01-01". */
  date: string | undefined;
}

export function DateText({ date }: DateTextProps): ReactElement {
  if (date === undefined) return <MissingValue />;
  return <time dateTime={date}>{formatDate(date)}</time>;
}
