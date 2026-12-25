import { expect, it } from "vitest";
import { PAGES } from "../pages";
import { type FrameKind, frameOf } from "./frameOf";

// Columns: nobody knows the user yet, ANONYMOUS, NO_VAULT, SETUP, LOCKED, OPEN, CLOSING, a newer state.
const STATES = [
  undefined,
  "ANONYMOUS",
  "NO_VAULT",
  "SETUP",
  "LOCKED",
  "OPEN",
  "CLOSING",
  "TEST_UNKNOWN",
];

const LETTERS: Record<string, FrameKind> = {
  w: "welcome",
  p: "public",
  l: "locked",
  o: "open",
};

/** The pages that differ from the others. */
const SPECIAL: Record<string, string> = {
  P01: "wwwwwwww",
  P02: "pppppppp",
  P31: "pppppppp",
};
const OTHERS = "pplllolp";

it.each(PAGES.map(({ pageId }) => pageId))(
  "%s has the right frame in each state",
  (pageId) => {
    const row = SPECIAL[pageId] ?? OTHERS;
    expect(STATES.map((state) => frameOf({ pageId }, state))).toEqual(
      Array.from(row, (letter) => LETTERS[letter]),
    );
  },
);
