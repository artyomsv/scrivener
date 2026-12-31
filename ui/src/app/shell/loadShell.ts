import { useEffect, useSyncExternalStore } from "react";

export type ShellParts = typeof import("./shellParts");

export interface LoadedShell {
  /** Undefined as long as the file is on its way. */
  parts?: ShellParts;
  /** The file did not come. The browser keeps this result, so only a new load of the app helps. */
  isMissing?: true;
}

let loaded: LoadedShell = {};
let load: Promise<void> | undefined;
const listeners = new Set<() => void>();

function tell(next: LoadedShell): void {
  loaded = next;
  for (const listener of listeners) listener();
}

async function read(): Promise<void> {
  try {
    tell({ parts: await import("./shellParts") });
  } catch {
    tell({ isMissing: true });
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
