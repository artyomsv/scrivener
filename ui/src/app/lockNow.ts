import type { QueryClient } from "@tanstack/react-query";
import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import type { LockScope } from "../api/generated";
import { lockedPage, setLockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { meQuery } from "./startQueries";

/** L01. The lock call can count as an action of the user, also when its answer is lost. */
const IDLE_MILLISECONDS = 15 * 60_000;

/** The nearer one of both ends. The idle end that the page knows can be an old one. */
function endOf(totalEnd: string | undefined): string | undefined {
  if (totalEnd === undefined) return undefined;
  const idleEnd = Date.now() + IDLE_MILLISECONDS;
  return new Date(Math.min(Date.parse(totalEnd), idleEnd)).toISOString();
}

/** First this page and the other tabs, then the server. Rejects if the server did not lock. */
export async function lockNow(
  client: QueryClient,
  scope: LockScope = "THIS",
): Promise<void> {
  const totalEnd = client.getQueryData(meQuery.queryKey)?.totalEndsAt;
  lockPage(client, "USER_LOCK");
  try {
    await apiFetch("/api/vault/lock", {
      method: "POST",
      json: { scope },
      userAction: true,
    });
  } catch (fault) {
    // Without a login there is no open vault. Another error is the end of this call by the next lock.
    if (fault instanceof ApiFault && fault.code !== "login_required") {
      setLockedPage({
        ...lockedPage(),
        failed: { scope, openUntil: endOf(totalEnd) },
      });
    }
    throw fault;
  }
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
}
