import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import type { Me } from "../api/generated";
import { endOf } from "./vaultTimes";

/**
 * After an unlock in another tab, the answer "locked" for the old cookie can be here before the new cookie. So
 * long the browser has for it (part 08, section 4).
 */
const WAIT_FOR_COOKIE = 300;

/** With the wait. The rest of the 1 second of part 08, section 4, is for the other tabs: they empty themselves. */
const LONGEST_QUESTION = 800;

export interface VaultQuestion {
  /** On the clock of performance.now(). */
  over: number;
  /** Nobody hears an answer any more. */
  stop: () => void;
}

/**
 * In the set-up the state is the same without a session, and only the end times tell it.
 *
 * @param isInSetUp the page that asks is in the set-up. For a page that was open, "SETUP" is the vault of another
 *     person, who has logged in since then
 */
export function hasSession(user: Me, isInSetUp: boolean): boolean {
  const isMine =
    user.appState === "OPEN" || (isInSetUp && user.appState === "SETUP");
  return isMine && endOf(user) !== undefined;
}

/**
 * All tabs have one login, so another person can have logged in since then. The same person after a logout counts
 * as another one too. A missing mark says nothing.
 *
 * @param mark the `loginMark` that the page knew when it heard "locked"
 */
export function isOtherLogin(user: Me, mark: string | undefined): boolean {
  const { loginMark } = user;
  return mark !== undefined && loginMark !== undefined && loginMark !== mark;
}

/**
 * Asks GET /api/me once, a short time after the answer "locked".
 *
 * @param onAnswer undefined: an error, or no answer in time
 * @param over the end of an earlier question that this one replaces. So two of them do not take longer than one
 */
export function askForVault(
  onAnswer: (user: Me | undefined) => void,
  over = performance.now() + LONGEST_QUESTION,
): VaultQuestion {
  const end = new AbortController();

  function stop(): void {
    clearTimeout(wait);
    clearTimeout(limit);
    end.abort();
  }

  function answer(user: Me | undefined): void {
    if (end.signal.aborted) return;
    stop();
    onAnswer(user);
  }

  async function ask(): Promise<void> {
    try {
      // Not the query: one that runs already has the old cookie.
      const { signal } = end;
      answer(await apiFetch("/api/me", { signal, userAction: false }));
    } catch (fault) {
      if (fault instanceof ApiFault) answer(undefined);
      // The page was cleared again, for example after another login. That says nothing about the vault.
      else if (!end.signal.aborted) await ask();
    }
  }

  const wait = setTimeout(() => void ask(), WAIT_FOR_COOKIE);
  const limit = setTimeout(
    () => {
      answer(undefined);
    },
    Math.max(0, over - performance.now()),
  );
  return { over, stop };
}
