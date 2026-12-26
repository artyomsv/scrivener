import { apiFetch } from "../api/apiFetch";
import type { StartCheck } from "../api/generated";
import type { StartedCheck } from "./vaultCode";

/** Asks for a check. It names only the kind, and never the code. */
export async function startUnlockCheck(
  json: StartCheck,
): Promise<StartedCheck> {
  const { id, vaultId } = await apiFetch("/api/vault/checks", {
    method: "POST",
    json,
    userAction: true,
  });
  return { checkId: id, vaultId };
}
