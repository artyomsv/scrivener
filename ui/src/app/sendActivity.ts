import type { QueryClient } from "@tanstack/react-query";
import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import { callInTime } from "../api/callLimit";
import { askIfLocked } from "./askIfLocked";
import { lockAsTold } from "./lockAsTold";
import { meQuery } from "./startQueries";
import { keepEndReason, keepEnds, userOf } from "./vaultTimes";

/**
 * Says that a person is there, and takes the new end. Rejects if the server did not say yes. But after
 * "vault_locked", the page is locked, and in the set-up it has asked how the vault is now.
 *
 * @param held ends the call and its question: another call changes the session
 */
export async function sendActivity(
  client: QueryClient,
  held: AbortSignal,
): Promise<void> {
  try {
    const answer = await callInTime("POST", (limit) =>
      apiFetch("/api/vault/activity", {
        method: "POST",
        json: {},
        signal: AbortSignal.any([held, limit]),
        userAction: true,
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
    const user = userOf(client);
    if (user?.appState === "SETUP") {
      await askIfLocked(client, held);
      return;
    }
    // As after a poll. The central reaction would also open the unlock page, for a page that can stay.
    keepEndReason(user);
    lockAsTold(client);
    void client.invalidateQueries({ queryKey: meQuery.queryKey });
  }
}
