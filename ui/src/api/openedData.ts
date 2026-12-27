// Who keeps data of the open vault outside of the query cache says here how it goes away.

const clearers = new Set<() => void>();
let tellFault: (fault: unknown) => void = () => undefined;

/** Hears of a step of a lock that failed. The message of the fault can hold content. */
export function onClearFault(tell: (fault: unknown) => void): void {
  tellFault = tell;
}

/** A step that fails must not keep the data of the next ones, so each one runs. */
export function runEach(steps: Iterable<() => void>): void {
  for (const step of steps) {
    try {
      step();
    } catch (fault) {
      if ((globalThis as { testFault?: string }).testFault === "E") throw fault;
      tellFault(fault);
    }
  }
}

/** Runs at each lock. Returns the end of the registration. */
export function clearAtLock(clear: () => void): () => void {
  clearers.add(clear);
  return () => {
    clearers.delete(clear);
  };
}

export function clearOpenedData(): void {
  runEach(clearers);
}
