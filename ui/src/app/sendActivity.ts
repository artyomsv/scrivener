import type { QueryClient } from "@tanstack/react-query";
import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import { callInTime } from "../api/callLimit";
import { askIfLocked } from "./askIfLocked";
import { meQuery } from "./startQueries";
import { keepEnds, userOf } from "./vaultTimes";

/**
 * Says that a person is there, and takes the new end. Rejects if the server did not say yes. After
 * "vault_locked", the page is locked, or it has the end of the session that another tab has started.
 *
 * @param held ends the call and its question: another call changes the session
 */
export async function sendActivity(
  client: QueryClient,
  held: AbortSignal,
  isAction = true,
): Promise<void> {
  try {
    const answer = await callInTime("POST", (limit) =>
      apiFetch("/api/vault/activity", {
        method: "POST",
        json: {},
        signal: AbortSignal.any([held, limit]),
        userAction: isAction,
        ownCode: "vault_locked",
      }),
    );
    keepEnds(client, answer);
    // A question that runs now can bring the end from before this call, so the page asks again.
    if (userOf(client)?.idleEndsAt !== answer.idleEndsAt) {
      void client.invalidateQueries({ queryKey: meQuery.queryKey });
    }
  } catch (fault) {
    if (!(fault instanceof ApiFault) || fault.code !== "vault_locked") {
      throw fault;
    }
    await askIfLocked(client, fault, held);
  }
}
