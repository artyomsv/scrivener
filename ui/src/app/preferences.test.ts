import { beforeEach, expect, it, vi } from "vitest";
import { readLanguage, storeLanguage } from "./preferences";

beforeEach(() => {
  localStorage.clear();
});

it("keeps the language under its fixed name", () => {
  expect(readLanguage()).toBeNull();
  storeLanguage("en");
  expect(readLanguage()).toBe("en");
  expect(localStorage.getItem("docvault.lang")).toBe("en");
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
    storeLanguage("en");
  }).not.toThrow();
  expect(readLanguage()).toBeNull();
});
