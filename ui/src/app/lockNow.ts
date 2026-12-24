import type { QueryClient } from "@tanstack/react-query";
import { apiFetch } from "../api/apiFetch";
import { forgetOpened } from "../api/queryClient";
import { endOpenPeriod } from "../session/openPeriod";

/** "Lock now" on screen X4: first this page, then the server. Rejects if the server did not lock. */
export async function lockNow(client: QueryClient): Promise<void> {
  endOpenPeriod();
  forgetOpened(client);
  await apiFetch("/api/vault/lock", {
    method: "POST",
    json: { scope: "THIS" },
    userAction: true,
  });
}
