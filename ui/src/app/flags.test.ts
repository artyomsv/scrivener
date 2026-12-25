import { expect, it } from "vitest";
import { flagOf, isOn, navigationOf } from "./flags";
import { PAGES } from "./pages";

const FLAGS = { "TEST-flag": ["P08", "P20"] };

function paths(
  features: string[],
  appState = "OPEN",
  ...roles: string[]
): string[] {
  const user = { appState, roles };
  return navigationOf(PAGES, features, FLAGS, user).map(({ path }) => path);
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
  expect(paths(["TEST-flag"], "OPEN", "corpus-editor")).toEqual(all);
  expect(paths([], "OPEN", "corpus-editor")).toEqual(
    all.filter((path) => path !== "/search"),
  );
});

it.each([
  ["LOCKED", ["/sources", "/activity", "/settings"]],
  ["NO_VAULT", ["/sources", "/activity", "/settings"]],
  ["SETUP", ["/sources", "/activity", "/settings"]],
  ["CLOSING", ["/activity", "/settings"]],
  ["ANONYMOUS", []],
  ["TEST_UNKNOWN", []],
])("in %s the navigation has only links that work", (state, shown) => {
  expect(paths(["TEST-flag"], state)).toEqual(shown);
});

it("the entry of the admin pages opens the first one that the role permits", () => {
  const last = (...roles: string[]) => paths([], "LOCKED", ...roles).at(-1);
  expect(last()).toBe("/settings");
  expect(last("operator")).toBe("/admin/operations");
  expect(last("corpus-editor", "operator")).toBe("/admin/corpus");
});
