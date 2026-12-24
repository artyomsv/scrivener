import { useLingui } from "@lingui/react";

export type TextFunction = (
  key: string,
  values?: Record<string, unknown>,
) => string;

/** Gives the text of a key in the current language. The component follows each switch. */
export function useText(): TextFunction {
  return useLingui()._;
}
