import type { QueryClient } from "@tanstack/react-query";
import { serverNow } from "../api/serverClock";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { keepLockReason } from "../session/returnPath";
import { meQuery } from "./startQueries";
import { endOf, userOf } from "./vaultTimes";

/** So long before the end, the page asks once: another tab can have moved it. */
const ASK_BEFORE = 5_000;

/** Undefined: no open vault, or this page is locked already. */
function openEnd(client: QueryClient): number | undefined {
  const user = userOf(client);
  if (user?.appState !== "OPEN" || lockedPage().isLocked) return undefined;
  return endOf(user);
}

/** The page is empty first. Only then it asks, because the server can be away. */
async function lockAtEnd(client: QueryClient): Promise<void> {
  const { idleEndsAt, totalEndsAt } = userOf(client) ?? {};
  if (idleEndsAt !== totalEndsAt) keepLockReason("IDLE");
  lockPage(client, "TIMED_OUT");
  const mine = lockedPage();
  try {
    const user = await client.query({ ...meQuery, staleTime: 0 });
    const isLonger = (endOf(user) ?? 0) > serverNow();
    // A hidden tab does not hear that the user works in another one.
    if (user.appState === "OPEN" && isLonger && lockedPage() === mine) {
      endPageLock();
    }
  } catch {
    // The page stays empty, and it says that nobody is sure.
  }
}

/** Locks the page at the end of the vault session, also without an answer. Returns the end. */
export function watchVaultEnd(client: QueryClient): () => void {
  let timer: ReturnType<typeof setTimeout> | undefined;
  let planned: number | undefined;
  let asked: number | undefined;

  function look(): void {
    clearTimeout(timer);
    planned = openEnd(client);
    if (planned === undefined) return;
    const left = planned - serverNow();
    if (left <= 0) {
      void lockAtEnd(client).then(look);
      return;
    }
    if (left <= ASK_BEFORE && asked !== planned) {
      asked = planned;
      void client.invalidateQueries({ queryKey: meQuery.queryKey });
    }
    timer = setTimeout(look, left > ASK_BEFORE ? left - ASK_BEFORE : left);
  }

  const stop = client.getQueryCache().subscribe(() => {
    if (openEnd(client) !== planned) look();
  });
  // A timer stands still while the device sleeps.
  document.addEventListener("visibilitychange", look);
  look();
  return () => {
    stop();
    clearTimeout(timer);
    document.removeEventListener("visibilitychange", look);
  };
}
