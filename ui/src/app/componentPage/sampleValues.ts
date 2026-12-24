import type { Option } from "../../design/primitives/OptionList";

export const YEARS = ["1970", "1969"];
export const PERSONS = ["TEST Person 1", "TEST Person 2"];
export const SUGGESTIONS = ["TEST Bank", "TEST Insurer"];

export function asOptions(values: readonly string[]): Option[] {
  return values.map((value) => ({ value, label: value }));
}
