import type { QueryClient } from "@tanstack/react-query";
import { lockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { freeOpenedReads, holdOpenedReads } from "../session/openPeriod";
import { tellTabs } from "../session/tabMessages";
import { meQuery } from "./startQueries";
import { askForVault, hasSession, isOtherLogin } from "./vaultQuestion";
import { keepEnds, userOf } from "./vaultTimes";

/**
 * After "vault_locked" for an activity call in the set-up. There is nothing to lock, and the typed input must not
 * go because another tab has just replaced the session. So the page first asks how the vault is now. Without a
 * session, an answer or an end in time, it forgets what it holds of the vault. No other tab hears of it: one of
 * them can open the vault just now. But when another person has logged in, they hear it at once: one of them can
 * have finished the set-up and show the papers of the person before.
 *
 * @param signal ends the question: a call that changes the session starts, and it decides
 */
export function askIfLocked(
  client: QueryClient,
  signal: AbortSignal,
): Promise<undefined> {
  const { promise, resolve } = Promise.withResolvers<undefined>();
  const mark = userOf(client)?.loginMark;
  holdOpenedReads();

  function end(): void {
    // A lock needs its own hold until the service has locked.
    if (!lockedPage().isLocked) freeOpenedReads();
    resolve(undefined);
  }

  const question = askForVault((user) => {
    const isOther = user !== undefined && isOtherLogin(user, mark);
    if (user !== undefined && hasSession(user, true) && !isOther) {
      keepEnds(client, user);
      // After "login_required", the page knows no user.
    } else if (userOf(client) !== undefined) {
      lockPage(client, "TIMED_OUT");
      if (isOther) tellTabs("locked");
      void client.invalidateQueries({ queryKey: meQuery.queryKey });
    }
    end();
  });
  signal.addEventListener("abort", () => {
    question.stop();
    end();
  });
  return promise;
}
