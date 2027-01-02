import { type Flags, FLAGS, flagOf } from "../flags";

const EXPORT = "P26";

/** True if the page "Export" can be opened. When its flag goes away later, this question goes with it. */
export function hasExport(
  features: readonly string[],
  flags: Flags = FLAGS,
): boolean {
  const flag = flagOf(EXPORT, flags);
  return flag !== undefined && features.includes(flag);
}
