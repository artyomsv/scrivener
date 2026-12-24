import type { TextFunction } from "./useText";

/** What a text needs of an ApiError (part 08, section 3.3). */
export interface ErrorFacts {
  code: string;
  requestId?: string | undefined;
  retryAfterSeconds?: number | undefined;
}

export interface ErrorText {
  sentence: string;
  /** Names the request. Only for the part "Details". Null: the answer had no request ID. */
  details: string | null;
}

/** i18n.ts gives back a key that has no text. The other key is for a code that we do not know. */
function textOr(
  text: TextFunction,
  key: string,
  otherKey: string,
  values?: Record<string, unknown>,
): string {
  const found = text(key, values);
  return found === key ? text(otherKey) : found;
}

/** The text of a code of README 11.2 or of "network". */
export function errorText(text: TextFunction, error: ErrorFacts): ErrorText {
  const { code, requestId, retryAfterSeconds = 0 } = error;
  // 0 minutes: the server named no time.
  const minutes = Math.ceil(retryAfterSeconds / 60);
  return {
    sentence: textOr(text, `error.${code}`, "error.internal_error", {
      minutes,
    }),
    details:
      requestId === undefined ? null : text("value.request", { id: requestId }),
  };
}

/** The text of a failure code of a job (README 10.3). */
export function failureText(text: TextFunction, code: string): string {
  return textOr(text, `failure.${code}`, "failure.internal_error");
}

/** The text of a field code (README 11.1). */
export function fieldErrorText(text: TextFunction, code: string): string {
  return textOr(text, `field_error.${code}`, "error.invalid_field");
}
