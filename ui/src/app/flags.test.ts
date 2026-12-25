import { expect, it } from "vitest";
import { flagOf, isOn, navigationOf } from "./flags";
import { PAGES } from "./pages";

const FLAGS = { "TEST-flag": ["P08", "P20"] };

function paths(features: string[]): string[] {
  return navigationOf(PAGES, features, FLAGS).map(({ path }) => path);
}

it("knows the flag of a page", () => {
  expect(flagOf("P08", FLAGS)).toBe("TEST-flag");
  expect(flagOf("P05", FLAGS)).toBeUndefined();
  expect(isOn("P08", [], FLAGS)).toBe(false);
  expect(isOn("P08", ["TEST-other"], FLAGS)).toBe(false);
  expect(isOn("P08", ["TEST-flag"], FLAGS)).toBe(true);
  expect(isOn("P05", [], FLAGS)).toBe(true);
});

it("a page that is off is not in the navigation", () => {
  const all = [
    "/",
    "/documents",
    "/search",
    "/years",
    "/analyst",
    "/questions",
    "/sources",
    "/activity",
    "/settings",
    "/admin/corpus",
  ];
  expect(paths(["TEST-flag"])).toEqual(all);
  expect(paths([])).toEqual(all.filter((path) => path !== "/search"));
});
