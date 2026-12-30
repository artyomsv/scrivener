import { useLayoutEffect, useState, useSyncExternalStore } from "react";

// Part 08, section 6.4: two dialogs are never open at the same time. Only the lock warning opens above
// another one.

interface AskingDialog {
  isAbove: boolean;
  /** Only for a dialog above another one: what had the focus in the dialog below. */
  below: HTMLElement | null;
}

/** The dialogs that ask to open, in their order. */
let places: readonly AskingDialog[] = [];
/** The open one of those that are not above. */
let open: AskingDialog | undefined;
/** What had the focus on the page before the dialog. */
let opener: HTMLElement | null = null;
const watchers = new Set<() => void>();

function change(next: readonly AskingDialog[]): void {
  places = next;
  // An open dialog stays open below the warning, but no other one opens until the warning is gone.
  if (open === undefined || !next.includes(open)) {
    open = next.some(({ isAbove }) => isAbove) ? undefined : next[0];
  }
  for (const tell of watchers) tell();
}

function keepFocus(place: AskingDialog): void {
  const active = document.activeElement;
  if (!(active instanceof HTMLElement) || active === document.body) return;
  if (place.isAbove) place.below = active;
  // One dialog can open in the same step in which another one closes. The focus is then still in the
  // old dialog or nowhere, so the opener of the old one stays.
  if (
    places.length === 0 &&
    active.closest("[role=dialog], [role=alertdialog]") === null
  ) {
    opener = active;
  }
}

function enter(place: AskingDialog): void {
  keepFocus(place);
  change([...places, place]);
}

function leave(place: AskingDialog): void {
  change(places.filter((each) => each !== place));
  // The focus is back by then. An element that is kept here would keep its page in the memory.
  setTimeout(() => {
    if (!places.includes(place)) place.below = null;
    if (places.length === 0) opener = null;
  }, 100);
}

function watch(tell: () => void): () => void {
  watchers.add(tell);
  return () => {
    watchers.delete(tell);
  };
}

export interface DialogPlace {
  /** False while this dialog waits for another one. */
  isShown: boolean;
  /** The element that gets the focus back. */
  opener: () => HTMLElement | null;
}

/** Gives the dialogs their turn. One that "isAbove" does not wait. */
export function useOnlyDialog(isOpen: boolean, isAbove: boolean): DialogPlace {
  const [place] = useState<AskingDialog>(() => ({ isAbove, below: null }));
  useLayoutEffect(() => {
    if (!isOpen) return undefined;
    enter(place);
    return () => {
      leave(place);
    };
  }, [isOpen, place]);
  const isShown = useSyncExternalStore(
    watch,
    () => isOpen && (isAbove ? places.includes(place) : open === place),
  );
  return {
    isShown,
    // The dialog below can be gone by then.
    opener: () => (place.below?.isConnected === true ? place.below : opener),
  };
}
