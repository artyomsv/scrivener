import { expect, it } from "vitest";
import { chooseLanguage, type LanguageSources } from "./language";

const cases: [LanguageSources, string][] = [
  [{ account: "en", stored: "de", browser: ["de"] }, "en"],
  [{ stored: "en", browser: ["de"] }, "en"],
  [{ stored: null, browser: ["en-GB", "de"] }, "en"],
  [{ stored: null, browser: ["DE-CH"] }, "de"],
  [{ stored: null, browser: ["fr-CH", "en"] }, "en"],
  [{ stored: null, browser: ["fr"] }, "de"],
  [{ stored: null, browser: [] }, "de"],
  [{ account: "TEST", stored: "TEST", browser: ["en"] }, "en"],
];

it.each(cases)("chooses for %j the language %s", (sources, language) => {
  expect(chooseLanguage(sources)).toBe(language);
});
