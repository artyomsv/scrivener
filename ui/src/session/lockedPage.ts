import { useSyncExternalStore } from "react";
import type { LockScope } from "../api/generated";
import { dropLockReason } from "./returnPath";

// What this page knows about its own lock (part 08, section 4). It wins over an older answer of the
// service: after a lock call that failed, GET /api/me still says "OPEN", and the page must stay empty.

export interface FailedLock {
  scope: LockScope;
  /** UTC. The latest time at which the vault ends by itself. Undefined if nobody knows it. */
  openUntil: string | undefined;
}

export interface LockedPage {
  /** From a lock until the next unlock. */
  isLocked: boolean;
  /** The server did not answer the last lock call. */
  failed?: FailedLock;
  /** The browser keeps this page for its button "Back". */
  isAway?: true;
}

let current: LockedPage = { isLocked: false };
const watchers = new Set<() => void>();

export function lockedPage(): LockedPage {
  return current;
}

export function setLockedPage(next: LockedPage): void {
  current = next;
  for (const tell of watchers) tell();
}

/** After an unlock in this tab or in another one. */
export function endPageLock(): void {
  // Else the next lock could show the reason of this one.
  dropLockReason();
  setLockedPage({ isLocked: false });
}

function watch(tell: () => void): () => void {
  watchers.add(tell);
  return () => {
    watchers.delete(tell);
  };
}

export function useLockedPage(): LockedPage {
  return useSyncExternalStore(watch, lockedPage);
}
