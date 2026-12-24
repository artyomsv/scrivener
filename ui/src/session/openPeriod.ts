import type { OpenPeriod } from "../api/sessionPort";

// Step 2 of a lock (part 08, section 4): running calls stop, and late answers are thrown away.

let number = 0;
let end = new AbortController();

export function openPeriod(): OpenPeriod {
  return { number, signal: end.signal };
}

/** The next call belongs to a new period. */
export function endOpenPeriod(): void {
  const old = end;
  number += 1;
  end = new AbortController();
  old.abort();
}
