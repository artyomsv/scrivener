import type { QueryClient } from "@tanstack/react-query";
import { startPolling } from "../api/changes";
import type { Changes } from "../api/generated";
import { lockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { meQuery } from "./startQueries";
import { keepEndReason, keepEnds, userOf } from "./vaultTimes";

/** What a poll says about the vault (part 08, section 4). */
function compare(client: QueryClient, answer: Changes): void {
  const user = userOf(client);
  if (user === undefined) return;
  if (user.appState === answer.appState) {
    keepEnds(client, answer);
    return;
  }
  if (user.appState === "OPEN" && !lockedPage().isLocked) {
    keepEndReason(client);
    lockPage(client, "REFUSED");
  }
  // The shell and the guard read the state only there.
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
}

/**
 * Polls as long as the page knows a user. Each new state starts a new loop without a cursor: after an
 * unlock, the page reads all its data again (part 03, section 12.1). Returns the end.
 */
export function watchServer(client: QueryClient): () => void {
  let known: string | undefined;
  let stopPolling: (() => void) | undefined;

  function look(): void {
    const state = userOf(client)?.appState;
    if (state === known) return;
    known = state;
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
