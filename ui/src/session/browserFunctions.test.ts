import { beforeEach, expect, it, vi } from "vitest";
import { missingFunctions } from "./browserFunctions";

beforeEach(() => {
  vi.stubGlobal("crypto", { subtle: {} });
  vi.stubGlobal("BroadcastChannel", class {});
});

it("finds nothing in a browser that has all", () => {
  expect(missingFunctions()).toEqual([]);
});

it("names what is missing", () => {
  vi.stubGlobal("BroadcastChannel", undefined);
  expect(missingFunctions()).toEqual(["tabMessages"]);
  // As on a page without TLS
  vi.stubGlobal("crypto", {});
  expect(missingFunctions()).toEqual(["encryption", "tabMessages"]);
  vi.stubGlobal("crypto", undefined);
  expect(missingFunctions()).toEqual(["encryption", "tabMessages"]);
});
