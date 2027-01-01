import { expect, it } from "vitest";
import { groupsOfKeyCode } from "./keyCode";

// V10 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const GROUPS = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN".split("-");
const KEY = GROUPS.join("");

it("reads the 9 groups, with and without the number of the key", () => {
  expect(groupsOfKeyCode(`DV1:${KEY}:1`)).toEqual(GROUPS);
  expect(groupsOfKeyCode(`DV1:${KEY}:12`)).toEqual(GROUPS);
  expect(groupsOfKeyCode(`DV1:${KEY}`)).toEqual(GROUPS);
});

it.each([
  ["an address", "https://example.org/"],
  ["an address with a key", `https://example.org/DV1:${KEY}:1`],
  ["a key without its start", KEY],
  ["another version", `DV2:${KEY}:1`],
  ["a short key", `DV1:${KEY.slice(1)}:1`],
  ["a long key", `DV1:0${KEY}:1`],
  ["a letter that no key has", `DV1:U${KEY.slice(1)}:1`],
  ["small letters", `DV1:${KEY.toLowerCase()}:1`],
  ["text after the number", `DV1:${KEY}:1 TEST`],
  ["a second line", `DV1:${KEY}:1\n`],
  ["nothing", ""],
])("refuses %s", (_, scanned) => {
  expect(groupsOfKeyCode(scanned)).toBeNull();
});
