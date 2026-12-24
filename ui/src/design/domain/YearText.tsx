import type { ReactElement } from "react";
import { MissingValue } from "./MissingValue";

export interface YearTextProps {
  year: number | undefined;
}

/** A year has no apostrophe. */
export function YearText({ year }: YearTextProps): ReactElement {
  if (year === undefined) return <MissingValue />;
  return <span>{String(year)}</span>;
}
