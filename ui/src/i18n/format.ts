import type { TextFunction } from "./useText";

// The table of part 08, section 17. The forms are the same in both languages.
// A value with a wrong form is a fault of the program. The error never names the value, because
// it can be content.

/** Shown for a missing value. The text components read it out as "no value". */
export const MISSING = "—";

const DECIMAL = /^(-?)0*(\d+)(?:\.(\d+))?$/;
const DATE = /^(\d{4})-(\d{2})-(\d{2})$/;

/** Groups the digits as in 1'234'567. */
function group(digits: string): string {
  return digits.replaceAll(/\B(?=(\d{3})+$)/g, "'");
}

/** Works on the text, so no digit is lost. Zeros at the end go, down to this number of decimals. */
function formatDecimal(value: string, decimals: number): string {
  const [, sign, whole, given = ""] = DECIMAL.exec(value) ?? [];
  if (whole === undefined) throw new RangeError("This is no decimal text");
  const fraction = given.replace(/0+$/, "").padEnd(decimals, "0");
  const isZero = /^0*$/.test(whole + fraction);
  const number = group(whole) + (fraction === "" ? "" : `.${fraction}`);
  return isZero ? number : `${sign ?? ""}${number}`;
}

/** `"1234.5"` gives `CHF 1'234.50`. More than 2 decimals stay. */
export function formatMoney(amount: string, currency: string): string {
  return `${currency} ${formatDecimal(amount, 2)}`;
}

/** `"12.50"` gives `12.5%`. */
export function formatPercent(percent: string): string {
  return `${formatDecimal(percent, 0)}%`;
}

/** `"2026-12-31"` gives `31.12.2026`. A date has no time zone, so it never becomes a `Date`. */
export function formatDate(date: string): string {
  const [, year, month, day] = DATE.exec(date) ?? [];
  if (year === undefined || month === undefined || day === undefined) {
    throw new RangeError("This is no date");
  }
  return `${day}.${month}.${year}`;
}

function twoDigits(part: number): string {
  return String(part).padStart(2, "0");
}

function localTime(time: string): Date {
  const local = new Date(time);
  if (Number.isNaN(local.getTime())) throw new RangeError("This is no time");
  return local;
}

/** A UTC time as `14:05` in the time zone of the device. For a time of the next hours. */
export function formatClock(time: string): string {
  const local = localTime(time);
  return `${twoDigits(local.getHours())}:${twoDigits(local.getMinutes())}`;
}

/** The day of a UTC time as `31.12.2026` in the time zone of the device. */
export function formatDay(time: string): string {
  const local = localTime(time);
  return `${twoDigits(local.getDate())}.${twoDigits(local.getMonth() + 1)}.${String(local.getFullYear())}`;
}

/** A UTC time as `31.12.2026, 14:05` in the time zone of the device. */
export function formatTime(time: string): string {
  return `${formatDay(time)}, ${formatClock(time)}`;
}

/** `1234567` gives `1.2 MB`. Below 1 MB in whole kB, below 1 kB in bytes. */
export function formatFileSize(bytes: number): string {
  if (!Number.isSafeInteger(bytes) || bytes < 0) {
    throw new RangeError("This is no file size");
  }
  if (bytes < 1_000) return `${String(bytes)} B`;
  const kilobytes = Math.round(bytes / 1_000);
  if (kilobytes < 1_000) return `${String(kilobytes)} kB`;
  return `${formatDecimal((bytes / 1_000_000).toFixed(1), 1)} MB`;
}

/** Whole micro-CHF, rounded to the nearest Rappen. Less than one Rappen is never shown as 0. */
export function formatAiCost(micros: number, text: TextFunction): string {
  if (!Number.isSafeInteger(micros) || micros < 0) {
    throw new RangeError("This is no cost");
  }
  if (micros > 0 && micros < 10_000) return text("value.cost_below_rappen");
  return formatMoney((Math.round(micros / 10_000) / 100).toFixed(2), "CHF");
}
