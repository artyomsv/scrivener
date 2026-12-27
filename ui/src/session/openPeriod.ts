import type { OpenPeriod } from "../api/sessionPort";

// Step 1 of a lock (part 08, section 4): running calls stop, and late answers are thrown away.

let number = 0;
let end = new AbortController();
let hold: PromiseWithResolvers<undefined> | undefined;

export function openPeriod(): OpenPeriod {
  return { number, signal: end.signal, mayRead: hold?.promise };
}

/** The next call belongs to a new period. */
export function endOpenPeriod(): void {
  const old = end;
  number += 1;
  end = new AbortController();
  old.abort();
}

/** From a lock in this browser until the service says that the vault is locked, or until an unlock. */
export function holdOpenedReads(): void {
  hold ??= Promise.withResolvers<undefined>();
}

export function freeOpenedReads(): void {
  hold?.resolve(undefined);
  hold = undefined;
}
