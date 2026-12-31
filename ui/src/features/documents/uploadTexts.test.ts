import { beforeEach, describe, expect, it, vi } from "vitest";
import type { PublicLimits } from "../../api/generated";
import { errorText } from "../../i18n/codeText";
import { i18n } from "../../i18n/i18n";
import { LANGUAGES } from "../../i18n/language";
import { loadTexts, switchLanguage } from "../../i18n/switchLanguage";
import type { PendingFile } from "../../session/pendingFiles";
import { stateText } from "./uploadTexts";

const LIMITS: PublicLimits = {
  fileBytes: 50_000_000,
  filePages: 200,
  filesPerUpload: 100,
  idleSeconds: 1,
  parallelUploads: 3,
  totalSeconds: 1,
  warningSeconds: 1,
};

/**
 * Each reason that ends a file: the checks of the page (part 08, page P05), and what the two calls of an
 * upload can answer (part 03). "state_conflict" is no reason: the page then reads the upload.
 */
const REASONS = [
  "file_too_large",
  "file_type_refused",
  "file_empty",
  "file_heic",
  "file_changed",
  "size_mismatch",
  "too_many_files",
  "vault_full",
];

function rowOf(part: Partial<PendingFile>): PendingFile {
  const file = new File(["TEST"], "TEST-file.pdf");
  return { id: "TEST", file, state: "REFUSED", sentBytes: 0, ...part };
}

function reasonOf(code: string): string {
  return stateText(i18n.t, LIMITS, rowOf({ problem: { status: 422, code } }));
}

describe.each(LANGUAGES)("the texts of a file in %s", (language) => {
  beforeEach(async () => {
    vi.stubGlobal("matchMedia", () => ({ matches: false }));
    await loadTexts(["documents"]);
    await switchLanguage(language);
  });

  it("T-UPL-01: each reason of a refusal has one text of its own", () => {
    const general = reasonOf("TEST-unknown");
    const texts = REASONS.map(reasonOf);
    for (const [place, text] of texts.entries()) {
      const code = REASONS[place] ?? "";
      // A key without its text stands there as the key.
      expect(text, code).not.toMatch(/\b(?:upload|error)\.[a-z_]+/);
      expect(text, code).not.toBe(general);
      // No number or name is missing in it.
      expect(text, code).not.toMatch(/[{}]/);
    }
    expect(new Set(texts).size).toBe(REASONS.length);
  });

  it("a full vault sends nobody to a delete or an export that the app does not have", () => {
    const text = reasonOf("vault_full");
    expect(text).not.toMatch(/delet|export|lösch/i);
    expect(text).not.toContain(
      errorText(i18n.t, { code: "vault_full" }).sentence,
    );
  });

  it("too many open uploads at the service do not name the limit of one choice", () => {
    const text = reasonOf("too_many_files");
    expect(text).not.toMatch(/\d/);
    expect(text).not.toContain(
      errorText(i18n.t, { code: "too_many_files" }).sentence,
    );
  });

  it("a HEIC photo has its own text on a device with the photo button", () => {
    const without = reasonOf("file_heic");
    vi.stubGlobal("matchMedia", () => ({ matches: true }));
    const withButton = reasonOf("file_heic");
    expect(withButton).not.toBe(without);
    expect(withButton).not.toMatch(/\bupload\./);
  });

  it.each([
    [1800, 30],
    [1801, 31],
    [31, 1],
  ])(
    "a file that waits for room names the minutes: %d seconds",
    (retryAfterSeconds, minutes) => {
      const problem = { status: 429, code: "too_many_requests" };
      const text = stateText(
        i18n.t,
        LIMITS,
        rowOf({ state: "LOST", problem: { ...problem, retryAfterSeconds } }),
      );
      expect(text).toContain(String(minutes));
      expect(text).not.toBe(
        stateText(i18n.t, LIMITS, rowOf({ state: "LOST" })),
      );
      expect(text).not.toMatch(/\bupload\.|[{}]/);
    },
  );

  it("the minutes are those of the real wait, if it is longer than Retry-After", () => {
    const problem = {
      status: 429,
      code: "too_many_requests",
      retryAfterSeconds: 60,
    };
    const row = (restSeconds?: number) =>
      stateText(i18n.t, LIMITS, rowOf({ state: "LOST", problem, restSeconds }));
    expect(row(60)).toBe(row());
    expect(row(60)).toContain("1");
    expect(row(160)).toContain("3");
    expect(row(160)).not.toContain("1");
  });

  it.each([undefined, 5, 30])(
    "a short wait names no time: %s seconds",
    (retryAfterSeconds) => {
      const problem = { status: 429, code: "too_many_requests" };
      expect(
        stateText(
          i18n.t,
          LIMITS,
          rowOf({ state: "LOST", problem: { ...problem, retryAfterSeconds } }),
        ),
      ).toBe(stateText(i18n.t, LIMITS, rowOf({ state: "LOST" })));
    },
  );
});

it("T-UPL-01: the reasons are not the same words in both languages", async () => {
  vi.stubGlobal("matchMedia", () => ({ matches: false }));
  await loadTexts(["documents"]);
  await switchLanguage("en");
  const english = REASONS.map(reasonOf);
  await switchLanguage("de");
  const german = REASONS.map(reasonOf);
  for (const [place, text] of german.entries()) {
    expect(text, REASONS[place]).not.toBe(english[place]);
  }
});
