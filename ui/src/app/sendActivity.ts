import type { QueryClient } from "@tanstack/react-query";
import { apiFetch } from "../api/apiFetch";
import { callInTime } from "../api/callLimit";
import { meQuery } from "./startQueries";
import { keepEnds, userOf } from "./vaultTimes";

/** Says that a person is there, and takes the new end. Rejects if the server did not say yes. */
export async function sendActivity(client: QueryClient): Promise<void> {
  const answer = await callInTime("POST", (signal) =>
    apiFetch("/api/vault/activity", {
      method: "POST",
      json: {},
      signal,
      userAction: true,
    }),
  );
  keepEnds(client, answer);
  // A question that runs now can bring the end from before this call, so the page asks again.
  if (userOf(client)?.idleEndsAt !== answer.idleEndsAt) {
    void client.invalidateQueries({ queryKey: meQuery.queryKey });
  }
}
