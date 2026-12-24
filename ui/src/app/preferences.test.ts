import { beforeEach, expect, it, vi } from "vitest";
import {
  type Preference,
  readPreference,
  readTheme,
  storePreference,
  switchTheme,
} from "./preferences";

beforeEach(() => {
  localStorage.clear();
  document.documentElement.removeAttribute("data-theme");
});

it("keeps each value under its fixed name, and stores no other name", () => {
  const names: Preference[] = ["theme", "lang", "layout"];
  for (const name of names) {
    expect(readPreference(name)).toBeNull();
    storePreference(name, `TEST-${name}`);
    expect(readPreference(name)).toBe(`TEST-${name}`);
  }
  expect(Object.keys(localStorage).sort()).toEqual([
    "docvault.lang",
    "docvault.layout",
    "docvault.theme",
  ]);
  expect(localStorage.getItem("docvault.lang")).toBe("TEST-lang");
});

it("shows and stores the chosen theme", () => {
  expect(readTheme()).toBe("system");
  switchTheme("dark");
  expect(document.documentElement.getAttribute("data-theme")).toBe("dark");
  expect(readTheme()).toBe("dark");
  switchTheme("light");
  expect(document.documentElement.getAttribute("data-theme")).toBe("light");
  switchTheme("system");
  expect(document.documentElement.hasAttribute("data-theme")).toBe(false);
  expect(readTheme()).toBe("system");
});

it("follows the system when the stored theme is unknown", () => {
  storePreference("theme", "TEST");
  expect(readTheme()).toBe("system");
});

it("works in a browser that refuses the storage", () => {
  vi.stubGlobal("localStorage", {
    getItem: () => {
      throw new Error("TEST");
    },
    setItem: () => {
      throw new Error("TEST");
    },
  });
  expect(() => {
    switchTheme("dark");
  }).not.toThrow();
  expect(document.documentElement.getAttribute("data-theme")).toBe("dark");
  expect(readPreference("theme")).toBeNull();
  expect(readTheme()).toBe("system");
});
