import { useSyncExternalStore } from "react";
import type { LockScope } from "../api/generated";
import { freeOpenedReads } from "./openPeriod";
import { dropLockReason } from "./returnPath";

// What this page knows about its own lock (part 08, section 4). It wins over an older answer of the
// service: after a lock call that failed, GET /api/me still says "OPEN", and the page must stay empty.

export interface FailedLock {
  state: "FAILED";
  scope: LockScope;
  /** False: the server answered with an error, so it is there. */
  isSilent: boolean;
  /**
   * UTC. The latest time at which the vault ends by itself. Undefined if nobody knows it, and for all
   * devices: another one can stay open for longer.
   */
  openUntil: string | undefined;
}

/** The last lock call of this page. Only "DONE" says that the server has locked. */
export type LockCall = { state: "RUNNING" } | { state: "DONE" } | FailedLock;

export interface LockedPage {
  /** From a lock until the next unlock. */
  isLocked: boolean;
  /** The service has said that the vault is locked. Without it, only this browser has locked. */
  isSure?: true;
  /** Undefined: this page did not call. */
  call?: LockCall;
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

/** The service says that the vault is not open. */
export function confirmLock(): void {
  if (!current.isLocked || current.isSure === true) return;
  setLockedPage({ ...current, isSure: true });
}

/** After an unlock in this tab or in another one. */
export function endPageLock(): void {
  // Else the next lock could show the reason of this one.
  dropLockReason();
  freeOpenedReads();
  setLockedPage({ isLocked: false });
}

/** Returns the end of the watch. */
export function watchLockedPage(tell: () => void): () => void {
  watchers.add(tell);
  return () => {
    watchers.delete(tell);
  };
}

/**
 * Waits for the end of a running lock call. It deletes the cookie of the vault, so an unlock that starts
 * before it would lose its new session.
 */
export function lockCallEnd(): Promise<void> {
  return new Promise((resolve) => {
    function look(): void {
      if (current.call?.state === "RUNNING") return;
      watchers.delete(look);
      resolve();
    }
    watchers.add(look);
    look();
  });
}

export function useLockedPage(): LockedPage {
  return useSyncExternalStore(watchLockedPage, lockedPage);
}
