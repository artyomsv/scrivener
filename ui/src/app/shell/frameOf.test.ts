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
  s: "start",
  w: "welcome",
  p: "public",
  l: "locked",
  o: "open",
};

/** The pages that differ from the others. */
const SPECIAL: Record<string, string> = {
  P01: "wwwwwwww",
  P02: "sspppppp",
  P31: "pppppppp",
  // Nobody is sent away from "Page not found", so its buttons stay.
  P32: "pplllolp",
};
const OTHERS = "sslllolp";

it.each(PAGES)("$pageId has the right frame in each state", (page) => {
  const row = SPECIAL[page.pageId] ?? OTHERS;
  expect(STATES.map((state) => frameOf(page, state))).toEqual(
    Array.from(row, (letter) => LETTERS[letter]),
  );
});

it.each(PAGES)("$pageId has buttons around a screen that stays", (page) => {
  const kind = page.pageId === "P01" ? "welcome" : "public";
  expect(
    [undefined, "ANONYMOUS"].map((state) => frameOf(page, state, false)),
  ).toEqual([kind, kind]);
});
