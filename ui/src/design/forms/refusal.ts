import type { ErrorFacts } from "../../i18n/codeText";

export interface FieldFault {
  name: string;
  code: string;
}

/** What a form reads of an ApiFault. "design" does not know "api" (part 08, section 2.2). */
export interface FormFault extends ErrorFacts {
  fields?: readonly FieldFault[] | undefined;
}

export interface Refusal {
  /** Grows with each refused submit. */
  attempt: number;
  fault: FormFault;
}

/** The caller stopped the call, or the vault was locked while it ran. Nobody has to read about it. */
export function isStopped(fault: unknown): boolean {
  return fault instanceof DOMException && fault.name === "AbortError";
}

function isFormFault(fault: unknown): fault is FormFault {
  return (
    typeof fault === "object" &&
    fault !== null &&
    "code" in fault &&
    typeof fault.code === "string"
  );
}

/** Keeps only these parts, never the error itself: its text can hold content. */
export function faultOf(fault: unknown): FormFault {
  if (!isFormFault(fault)) return { code: "internal_error" };
  const { code, requestId, retryAfterSeconds, fields } = fault;
  return { code, requestId, retryAfterSeconds, fields };
}
