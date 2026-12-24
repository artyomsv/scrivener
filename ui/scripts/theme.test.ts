// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { JSDOM } from "jsdom";
import { expect, it } from "vitest";
import { chooseLanguage } from "../src/i18n/language.ts";

const CODE = readFileSync(
  path.resolve(import.meta.dirname, "../public/theme.js"),
  "utf8",
);

interface Sample {
  stored?: Record<string, string>;
  browser?: string[];
  storage?: "refused";
}

/** The attributes of the page after public/theme.js ran in it. */
function pageAfter({ stored = {}, browser = [], storage }: Sample) {
  const { window } = new JSDOM("<!doctype html>", {
    url: "https://app.localhost/",
    runScripts: "outside-only",
  });
  for (const [name, value] of Object.entries(stored)) {
    window.localStorage.setItem(name, value);
  }
  if (storage === "refused") {
    Object.defineProperty(window, "localStorage", {
      get: () => {
        throw new Error("TEST");
      },
    });
  }
  Object.defineProperty(window.navigator, "languages", { value: browser });
  window.eval(CODE);
  const page = window.document.documentElement;
  return { theme: page.getAttribute("data-theme"), lang: page.lang };
}

const THEMES: [stored: string, attribute: string | null][] = [
  ["light", "light"],
  ["dark", "dark"],
  ["system", null],
  ["TEST", null],
];

it.each(THEMES)(
  "the stored theme %s gives data-theme %s",
  (theme, attribute) => {
    const page = pageAfter({ stored: { "docvault.theme": theme } });
    expect(page.theme).toBe(attribute);
  },
);

it("without a stored theme the system decides", () => {
  expect(pageAfter({}).theme).toBeNull();
});

const LANGUAGES: [stored: string | undefined, browser: string[]][] = [
  ["en", ["de-CH"]],
  ["de", ["en-US"]],
  ["fr", ["en-GB", "de"]],
  [undefined, ["fr-CH", "de-CH", "en"]],
  [undefined, ["EN-us"]],
  [undefined, ["fr"]],
  [undefined, []],
];

it.each(LANGUAGES)(
  "chooses the language like the app: %s, %j",
  (stored, browser) => {
    const page = pageAfter({
      stored: stored === undefined ? {} : { "docvault.lang": stored },
      browser,
    });
    expect(page.lang).toBe(chooseLanguage({ stored, browser }));
  },
);

it("works in a browser that refuses the storage", () => {
  const page = pageAfter({ storage: "refused", browser: ["en"] });
  expect(page).toEqual({ theme: null, lang: "en" });
});
