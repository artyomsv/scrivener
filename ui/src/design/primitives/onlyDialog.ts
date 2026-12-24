import { useLayoutEffect, useState, useSyncExternalStore } from "react";

// Part 08, section 6.4: two dialogs are never open at the same time.

/** The dialogs that ask for the place, in their order. Only the first one is open. */
let places: readonly symbol[] = [];
/** What had the focus on the page before the dialog. */
let opener: HTMLElement | null = null;
const watchers = new Set<() => void>();

function change(next: readonly symbol[]): void {
  places = next;
  for (const tell of watchers) tell();
}

function enter(place: symbol): void {
  const active = document.activeElement;
  // One dialog can open in the same step in which another one closes. The focus is then still in the
  // old dialog or nowhere, so the opener of the old one stays.
  if (
    places.length === 0 &&
    active instanceof HTMLElement &&
    active !== document.body &&
    active.closest("[role=dialog], [role=alertdialog]") === null
  ) {
    opener = active;
  }
  change([...places, place]);
}

function leave(place: symbol): void {
  change(places.filter((each) => each !== place));
  // The focus is back by then. An element that is kept here would keep its page in the memory.
  setTimeout(() => {
    if (places.length === 0) opener = null;
  }, 100);
}

function watch(tell: () => void): () => void {
  watchers.add(tell);
  return () => {
    watchers.delete(tell);
  };
}

/** False while another dialog is open. This one opens when it is the first in the row. */
export function useOnlyDialog(isOpen: boolean): boolean {
  const [place] = useState(() => Symbol("dialog"));
  useLayoutEffect(() => {
    if (!isOpen) return undefined;
    enter(place);
    return () => {
      leave(place);
    };
  }, [isOpen, place]);
  return useSyncExternalStore(watch, () => isOpen && places[0] === place);
}

/** The element that gets the focus back. */
export function openerOfDialog(): HTMLElement | null {
  return opener;
}
