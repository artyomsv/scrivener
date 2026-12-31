import { useSyncExternalStore } from "react";

// A page of the open vault keeps content in its own state too: a chosen row, an open form, a typed text.
// A lock removes the page. After another login the page stays, so the part that has such a state takes
// this number as its key and is built again (part 08, section 4).

let number = 0;
const watchers = new Set<() => void>();

/** Each part of a page that uses the number loses what it keeps in its own state. */
export function dropPageState(): void {
  number += 1;
  for (const tell of watchers) tell();
}

function watch(tell: () => void): () => void {
  watchers.add(tell);
  return () => {
    watchers.delete(tell);
  };
}

/** Another number says that the part must be built again. */
export function usePageStateNumber(): number {
  return useSyncExternalStore(watch, () => number);
}
