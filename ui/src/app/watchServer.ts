import type { QueryClient } from "@tanstack/react-query";
import { startPolling } from "../api/changes";
import type { Changes, Me } from "../api/generated";
import { lockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { meQuery } from "./startQueries";
import { keepEndReason, keepEnds, userOf } from "./vaultTimes";

/** The service says that the vault is not open any more. */
function lockAsTold(client: QueryClient, before: Me): void {
  if (lockedPage().isLocked) return;
  keepEndReason(before && undefined);
  lockPage(client, "OTHER_TAB");
}

/** What a poll says about the vault (part 08, section 4). */
function compare(client: QueryClient, answer: Changes): void {
  const user = userOf(client);
  if (user === undefined) return;
  if (user.appState === answer.appState) {
    keepEnds(client, answer);
    return;
  }
  if (user.appState === "OPEN") lockAsTold(client, user);
  // The shell and the guard read the state only there.
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
}

/**
 * Polls as long as the page knows a user. Each new state starts a new loop without a cursor: after an
 * unlock, the page reads all its data again (part 03, section 12.1). Returns the end.
 */
export function watchServer(client: QueryClient): () => void {
  let known: Me | undefined;
  let stopPolling: (() => void) | undefined;

  function look(): void {
    const before = known;
    known = userOf(client);
    const state = known?.appState;
    if (state === before?.appState) return;
    // GET /api/me can say it before a poll does. Without a user, the logout has emptied the page already.
    if (before?.appState === "OPEN" && state !== undefined) {
      lockAsTold(client, before);
    }
    stopPolling?.();
    stopPolling =
      state === undefined || state === "ANONYMOUS"
        ? undefined
        : startPolling(client, (answer) => {
            compare(client, answer);
          });
  }

  const stop = client.getQueryCache().subscribe(look);
  look();
  return () => {
    stop();
    stopPolling?.();
  };
}
