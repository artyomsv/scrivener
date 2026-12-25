import { describe, expect, it } from "vitest";
import { referencePictures, sheetOf } from "./fixtures/reference.ts";

const viewsOf = (id: string, state: string) =>
  referencePictures(id, state).map(({ device, theme, width }) => [
    device,
    theme,
    width,
  ]);

describe("pictures of the reference design", () => {
  it("has three views of the normal state", () => {
    expect(viewsOf("p01", "ready")).toEqual([
      ["desktop", "light", 1280],
      ["desktop", "dark", 1280],
      ["phone", "light", 390],
    ]);
  });

  it("has one view of another state", () => {
    expect(referencePictures("p01", "logged-out")).toEqual([
      {
        file: "pages/p01/logged-out-desktop-light.jpg",
        device: "desktop",
        theme: "light",
        width: 1280,
        height: 900,
      },
    ]);
  });

  it("has two views of a dialog", () => {
    expect(viewsOf("ai-consent-read", "dialog")).toEqual([
      ["desktop", "light", 1280],
      ["phone", "light", 390],
    ]);
  });

  it("names a page that is not in the index", () => {
    expect(() => referencePictures("TEST-page", "ready")).toThrow(
      'design/reference/index.json has no page or dialog "TEST-page".',
    );
  });

  it("names a state that is not in the index, and the ones that are", () => {
    expect(() => referencePictures("p01", "TEST-state")).toThrow(
      'has no state "TEST-state" of "p01". It has: ready, logged-out, login-ended, deleted, error.',
    );
    expect(() => referencePictures("ai-consent-read", "ready")).toThrow(
      "It has: dialog.",
    );
  });

  it("puts the reference on the left and names both sides", () => {
    const sheet = sheetOf("TEST-title", "data:TEST-left", "data:TEST-right");
    const parts = [
      "Reference: TEST-title",
      "data:TEST-left",
      "Built page: TEST-title",
      "data:TEST-right",
    ].map((part) => sheet.indexOf(part));
    expect(parts).not.toContain(-1);
    expect(parts).toEqual(parts.toSorted((a, b) => a - b));
  });
});
