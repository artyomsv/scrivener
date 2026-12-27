import type { QueryClient } from "@tanstack/react-query";
import { ApiFault } from "../api/apiError";
import type { Me } from "../api/generated";
import { react } from "../api/reactions";
import { lockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { freeOpenedReads, holdOpenedReads } from "../session/openPeriod";
import { meQuery } from "./startQueries";
import { endOf, keepEnds, userOf } from "./vaultTimes";

/** Part 08, section 4: a locked page is empty after 1 second. */
const LONGEST_QUESTION = 1_000;

/** In the set-up the state is the same without a session, and only the end times tell it. */
function hasSession(user: Me): boolean {
  return (
    user.appState === "SETUP" ||
    (user.appState === "OPEN" && endOf(user) !== undefined)
  );
}

/**
 * After "vault_locked" for an activity call. It can be of a session that another tab has just replaced, so it
 * does not lock by itself. The page asks once how the vault is now, and it locks if the vault is not open, if
 * the answer is an error, or if none comes in time.
 *
 * @param fault what the activity call threw
 * @param signal ends the question without a lock: a call that changes the session starts, and it decides
 */
export async function askIfLocked(
  client: QueryClient,
  fault: ApiFault,
  signal: AbortSignal,
): Promise<void> {
  function lock(): void {
    if (userOf(client)?.appState !== "SETUP") {
      react(fault);
      return;
    }
    // The set-up has nothing to lock. No other tab hears of it: one of them can open the vault just now.
    lockPage(client, "TIMED_OUT");
    void client.invalidateQueries({ queryKey: meQuery.queryKey });
  }

  const timer = setTimeout(lock, 60 * LONGEST_QUESTION);
  signal.addEventListener("abort", () => {
    clearTimeout(timer);
  });
  holdOpenedReads();
  try {
    // Not the query: one that runs already can bring an answer from before the lock.
    const user = await client.query({ ...meQuery, staleTime: 0 });
    if (hasSession(user)) {
      keepEnds(client, user);
      setTimeout(() => {
        void askIfLocked(client, fault, signal);
      }, LONGEST_QUESTION);
    } else lock();
  } catch (error) {
    // Any other error: a lock or the signal has stopped the question. After "login_required", the page knows
    // no user.
    if (error instanceof ApiFault && userOf(client) !== undefined) lock();
  } finally {
    clearTimeout(timer);
    // A lock needs its own hold until the service has locked.
    if (!lockedPage().isLocked) freeOpenedReads();
  }
}
