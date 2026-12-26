import { apiFetch } from "../api/apiFetch";
import type { SecretKind } from "./unlockSecret";
import type { StartedCheck } from "./vaultCode";

/** StartCheck of part 03, section 9.1. */
export interface CheckRequest {
  purpose: "UNLOCK" | "ENROL_METHOD";
  methodKind: SecretKind;
  /** Only for the method of a set-up. For an unlock the service takes the active one. */
  methodId?: string;
}

/** The answer has no type yet, because the service does not have this path on master (E10-08). */
export function idOf(answer: unknown, name = "id"): string {
  const value =
    typeof answer === "object" && answer !== null
      ? (answer as Record<string, unknown>)[name]
      : undefined;
  if (typeof value !== "string") throw new TypeError("An answer has no ID");
  return value;
}

/** Asks for a check. It names only the kind, and never the code. */
export async function startUnlockCheck(
  json: CheckRequest,
): Promise<StartedCheck> {
  const answer: unknown = await apiFetch("/api/vault/checks", {
    method: "POST",
    json,
    userAction: true,
  });
  return { checkId: idOf(answer), vaultId: idOf(answer, "vaultId") };
}
