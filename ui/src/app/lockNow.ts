import type { QueryClient } from "@tanstack/react-query";
import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import type { LockScope } from "../api/generated";
import { serverNow } from "../api/serverClock";
import {
  type LockCall,
  lockedPage,
  setLockedPage,
} from "../session/lockedPage";
import { isPageLocked, lockPage } from "../session/lockPage";
import { keepLockReason } from "../session/returnPath";
import { tellTabs } from "../session/tabMessages";
import { meQuery, publicConfigQuery } from "./startQueries";

/** L01, as long as the page has not read the value of the service. */
const IDLE_SECONDS = 15 * 60;

/** Then the page says that nobody knows if the vault is locked. */
const LIMIT_MILLISECONDS = 10_000;

/**
 * The nearer one of both ends. The idle end that the page knows can be an old one, and the lock call can
 * count as an action of the user, also when its answer is lost.
 */
function endOf(
  client: QueryClient,
  totalEnd: string | undefined,
): string | undefined {
  if (totalEnd === undefined) return undefined;
  const config = client.getQueryData(publicConfigQuery.queryKey);
  const seconds = config?.limits.idleSeconds ?? IDLE_SECONDS;
  const idleEnd = serverNow() + seconds * 1000;
  return new Date(Math.min(Date.parse(totalEnd), idleEnd)).toISOString();
}

/** Rejects also when the time is over. A call that the next lock has stopped gives an AbortError. */
async function callServer(scope: LockScope): Promise<void> {
  const limit = new AbortController();
  const timer = setTimeout(() => {
    limit.abort();
  }, LIMIT_MILLISECONDS);
  try {
    await apiFetch("/api/vault/lock", {
      method: "POST",
      json: { scope },
      signal: limit.signal,
      userAction: true,
    });
  } catch (fault) {
    if (!limit.signal.aborted) throw fault;
    throw new ApiFault({ status: 0, code: "network" }, "POST");
  } finally {
    clearTimeout(timer);
  }
}

/** First this page and the other tabs, then the server. Rejects if the server did not lock. */
export async function lockNow(
  client: QueryClient,
  scope: LockScope = "THIS",
): Promise<void> {
  const totalEnd = client.getQueryData(meQuery.queryKey)?.totalEndsAt;
  lockPage(client, "USER_LOCK");
  const running: LockCall = { state: "RUNNING" };
  setLockedPage({ ...lockedPage(), call: running });
  // False after another lock, or when another tab has opened the vault again.
  const isLast = () => lockedPage().call === running;
  try {
    await callServer(scope);
  } catch (fault) {
    if (!(fault instanceof ApiFault) || !isLast()) throw fault;
    // Without a login there is no open vault.
    if (fault.code === "login_required") {
      setLockedPage({ isLocked: lockedPage().isLocked });
      throw fault;
    }
    setLockedPage({
      ...lockedPage(),
      call: {
        state: "FAILED",
        scope,
        isSilent: fault.status === 0,
        openUntil: scope === "ALL" ? undefined : endOf(client, totalEnd),
      },
    });
    tellTabs("locked");
    throw fault;
  }
  if (isLast()) {
    keepLockReason("USER_LOCK");
    setLockedPage({ ...lockedPage(), call: { state: "DONE" } });
  } else if (!isPageLocked(client)) {
    // Another tab has opened the vault in the meantime, and this answer has deleted its cookie.
    lockPage(client, "REFUSED");
  }
  // Again: a tab that started during the call did not hear the first message, and it can have read "OPEN".
  tellTabs("locked");
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
}
