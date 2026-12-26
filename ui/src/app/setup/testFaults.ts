import { ApiFault } from "../../api/apiError";

/** Another tab has started again or has tested the code, or an answer got lost. */
export const CHANGED = ["not_found", "state_conflict", "unlock_failed"];

export function isTestFailed(fault: unknown): boolean {
  return fault instanceof ApiFault && fault.code === "method_test_failed";
}
