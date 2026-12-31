import { useEffect, useSyncExternalStore } from "react";

export type ShellParts = typeof import("./shellParts");

export interface LoadedShell {
  /** Undefined as long as the file is on its way. */
  parts?: ShellParts;
  /** The file did not come, or not in time. The browser keeps a fault, so only a new load of the app helps. */
  isMissing?: true;
}

/**
 * From the start of the load. Then a file that hangs counts as missing, and also one that is only very slow.
 * Else the page would load for ever, without "Lock now".
 */
const LIMIT_MS = 30_000;

let loaded: LoadedShell = {};
let load: Promise<void> | undefined;
const listeners = new Set<() => void>();

function tell(next: LoadedShell): void {
  loaded = next;
  for (const listener of listeners) listener();
}

async function read(): Promise<void> {
  const timer = setTimeout(() => {
    tell({ isMissing: true });
  }, LIMIT_MS);
  try {
    tell({ parts: await import("./shellParts") });
  } catch {
    tell({ isMissing: true });
  } finally {
    clearTimeout(timer);
  }
}

/** Loads the shell once. It never rejects: useLoadedShell says what came. */
export function loadShell(): Promise<void> {
  load ??= read();
  return load;
}

function onLoaded(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

/**
 * The shell, and the start of its load. AppLayout shows no page of a person who is logged in before it is
 * there. So "Lock now" and the warning before the lock never wait for a file at the moment of need.
 */
export function useLoadedShell(isWanted: boolean): LoadedShell {
  useEffect(() => {
    if (isWanted) void loadShell();
  }, [isWanted]);
  return useSyncExternalStore(onLoaded, () => loaded);
}
