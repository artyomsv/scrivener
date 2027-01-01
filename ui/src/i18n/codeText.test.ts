import { readFileSync } from "node:fs";
import path from "node:path";
import { beforeEach, describe, expect, it } from "vitest";
import { codeKeys } from "../test/catalogueProblems";
import { errorText, failureText, fieldErrorText } from "./codeText";
import { i18n } from "./i18n";
import { LANGUAGES } from "./language";
import { switchLanguage } from "./switchLanguage";

const README = path.resolve(
  import.meta.dirname,
  "../../../docs/spec/README.md",
);
const keys = codeKeys(readFileSync(README, "utf8"));
const REQUEST_ID = "00000000-0000-4000-8000-000000000000";

const GENERAL = {
  en: 'Something went wrong. Try again. If it happens again, give the operator the number under "Details".',
  de: "Etwas ist schiefgegangen. Versuchen Sie es erneut. Wenn es wieder passiert, geben Sie dem Betreiber die Nummer unter «Details».",
};
const REQUEST = { en: `Request ${REQUEST_ID}`, de: `Anfrage ${REQUEST_ID}` };
const TECHNICAL = {
  en: "A technical error. The original is safe.",
  de: "Ein technischer Fehler. Das Original ist sicher.",
};
// A key change stops a reading too, so the text must not say that the person did it.
const STOPPED = {
  en: "The reading was stopped. The original is safe.",
  de: "Das Lesen wurde gestoppt. Das Original ist sicher.",
};
const FIELDS = {
  en: "Check the marked fields.",
  de: "Prüfen Sie die markierten Felder.",
};
const TOO_MANY = {
  en: ["Wait some minutes.", "Wait 1 minute.", "Wait 2 minutes."],
  de: [
    "Warten Sie einige Minuten.",
    "Warten Sie 1 Minute.",
    "Warten Sie 2 Minuten.",
  ],
};

const SHOWN: Readonly<Record<string, (code: string) => string>> = {
  error: (code) => errorText(i18n.t, { code }).sentence,
  failure: (code) => failureText(i18n.t, code),
  field_error: (code) => fieldErrorText(i18n.t, code),
};

describe.each(LANGUAGES)("T-UIX-06 texts of the codes in %s", (language) => {
  beforeEach(async () => {
    await switchLanguage(language);
  });

  it.each(keys)("%s shows its own text", (key) => {
    const [prefix = "", code = ""] = key.split(".");
    const shown = SHOWN[prefix]?.(code);
    expect(shown).not.toBe(key);
    expect(shown).toBe(i18n.t(key, { minutes: 0 }));
  });

  it("internal_error and an unknown code show the general text and the request ID", () => {
    for (const code of ["internal_error", "TEST", "constructor", ""]) {
      expect(errorText(i18n.t, { code, requestId: REQUEST_ID })).toEqual({
        sentence: GENERAL[language],
        details: REQUEST[language],
      });
    }
  });

  it("has no details without a request ID", () => {
    expect(errorText(i18n.t, { code: "network" }).details).toBeNull();
  });

  it("an unknown failure code or field code shows a general text", () => {
    expect(failureText(i18n.t, "TEST")).toBe(TECHNICAL[language]);
    expect(fieldErrorText(i18n.t, "TEST")).toBe(FIELDS[language]);
  });

  it("a stopped reading does not say who stopped it", () => {
    expect(failureText(i18n.t, "cancelled")).toBe(STOPPED[language]);
  });

  it("too_many_requests names the minutes, rounded up", () => {
    const code = "too_many_requests";
    const sentences = [undefined, 60, 61].map(
      (retryAfterSeconds) =>
        errorText(i18n.t, { code, retryAfterSeconds }).sentence,
    );
    expect(sentences).toEqual(
      TOO_MANY[language].map((end) => expect.stringContaining(end) as string),
    );
  });
});
