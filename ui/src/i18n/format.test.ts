import { describe, expect, it } from "vitest";
import {
  formatAiCost,
  formatDate,
  formatDay,
  formatFileSize,
  formatClock,
  formatMoney,
  formatPercent,
  formatTime,
} from "./format";
import { i18n } from "./i18n";
import { LANGUAGES } from "./language";
import { switchLanguage } from "./switchLanguage";

describe("formatMoney", () => {
  it.each([
    ["1234.5", "CHF 1'234.50"],
    ["0", "CHF 0.00"],
    ["0.01", "CHF 0.01"],
    ["-0.01", "CHF -0.01"],
    ["-1234.5", "CHF -1'234.50"],
    ["-0.00", "CHF 0.00"],
    ["007", "CHF 7.00"],
    ["999", "CHF 999.00"],
    ["1000", "CHF 1'000.00"],
    ["0.0100", "CHF 0.01"],
    ["0.015", "CHF 0.015"],
    // A JavaScript number loses digits of the last two.
    ["123456789012.34", "CHF 123'456'789'012.34"],
    [
      "123456789012345678901234567890.12",
      "CHF 123'456'789'012'345'678'901'234'567'890.12",
    ],
  ])("gives for %s the text %s", (amount, text) => {
    expect(formatMoney(amount, "CHF")).toBe(text);
  });

  it.each(["", " ", "TEST", "1e3", "1'000", "1.", ".5", "+1", "NaN"])(
    'refuses "%s" and does not name it',
    (amount) => {
      expect(() => formatMoney(amount, "CHF")).toThrow(
        /^This is no decimal text$/,
      );
    },
  );
});

it.each([
  ["12.5", "12.5%"],
  ["12.50", "12.5%"],
  ["100", "100%"],
  ["0", "0%"],
  ["-0.5", "-0.5%"],
])("formatPercent gives for %s the text %s", (percent, text) => {
  expect(formatPercent(percent)).toBe(text);
});

it("formatDate turns the parts around and refuses other forms", () => {
  expect(formatDate("2026-12-31")).toBe("31.12.2026");
  expect(formatDate("1970-01-01")).toBe("01.01.1970");
  expect(() => formatDate("1970-01-01T00:00:00Z")).toThrow(/^This is no date$/);
});

it("formatClock shows only the hours and minutes of the device", () => {
  expect(formatClock(new Date(1970, 0, 1, 4, 7).toISOString())).toBe("04:07");
  expect(() => formatClock("TEST")).toThrow(/^This is no time$/);
});

it("formatDay shows the day in the time zone of the device", () => {
  expect(formatDay(new Date(1970, 0, 2, 0, 0).toISOString())).toBe(
    "02.01.1970",
  );
  expect(() => formatDay("TEST")).toThrow(/^This is no time$/);
});

it("formatTime shows the time zone of the device with 24 hours", () => {
  const afternoon = new Date(2026, 11, 31, 14, 5).toISOString();
  expect(formatTime(afternoon)).toBe("31.12.2026, 14:05");
  const night = new Date(1970, 0, 2, 0, 0).toISOString();
  expect(formatTime(night)).toBe("02.01.1970, 00:00");
  expect(() => formatTime("TEST")).toThrow(/^This is no time$/);
});

it.each([
  [0, "0 B"],
  [999, "999 B"],
  [1_000, "1 kB"],
  [999_499, "999 kB"],
  [999_500, "1.0 MB"],
  [1_234_567, "1.2 MB"],
  [1_000_000_000, "1'000.0 MB"],
])("formatFileSize gives for %d the text %s", (bytes, text) => {
  expect(formatFileSize(bytes)).toBe(text);
});

describe.each(LANGUAGES)("formatAiCost in %s", (language) => {
  it.each([
    [0, "CHF 0.00"],
    [10_000, "CHF 0.01"],
    [14_999, "CHF 0.01"],
    [15_000, "CHF 0.02"],
    [1_234_560_000, "CHF 1'234.56"],
  ])("gives for %d the text %s", async (micros, text) => {
    await switchLanguage(language);
    expect(formatAiCost(micros, i18n.t)).toBe(text);
  });

  it("shows a cost below one Rappen as such, not as 0", async () => {
    await switchLanguage(language);
    const text = { en: "less than CHF 0.01", de: "weniger als CHF 0.01" };
    expect(formatAiCost(1, i18n.t)).toBe(text[language]);
    expect(formatAiCost(9_999, i18n.t)).toBe(text[language]);
  });
});

it.each([-1, 0.5, Number.NaN])("refuses the size and the cost %d", (value) => {
  expect(() => formatFileSize(value)).toThrow(/^This is no file size$/);
  expect(() => formatAiCost(value, i18n.t)).toThrow(/^This is no cost$/);
});
