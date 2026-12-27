import { createContext } from "react";

/** Asks the person, and then calls one of the two. The answer takes the question back. */
type Ask = (go: () => void, stay: () => void) => () => void;

/** Between the forms and the router, because "design" does not know the pages. */
export interface PageExit {
  /** A form with unsaved input. The answer takes it back. */
  hold: (ask: Ask) => () => void;
  isHeld: () => boolean;
  /** The question speaks about the whole page, so one form asks for all. */
  ask: Ask;
}

export function makePageExit(): PageExit {
  const held = new Set<Ask>();
  return {
    hold: (ask) => {
      held.add(ask);
      return () => {
        held.delete(ask);
      };
    },
    isHeld: () => held.size > 0,
    ask: (go, stay) => {
      const last = [...held].at(-1);
      // A lock can take the form away in between.
      if (last !== undefined) return last(go, stay);
      go();
      return () => undefined;
    },
  };
}

/** Null: the form is not on a page of the router. */
export const PageExitContext = createContext<PageExit | null>(null);
