import { expect, it, vi } from "vitest";
import {
  makeUnlockSecret,
  readSecretText,
  writeQrText,
  writeSecretText,
} from "./unlockSecret";

// V10 and V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const SECRET = Uint8Array.from({ length: 20 }, (_, index) => index);
const FORM = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK";
const VAULT_CODE = `${FORM}-FVAM`;
const RECOVERY_KEY = `${FORM}-PKBN`;

it("V10 and V12: writes the exact text with the check group of each kind", async () => {
  expect(await writeSecretText(SECRET, "RECOVERY_KEY")).toBe(RECOVERY_KEY);
  expect(await writeSecretText(SECRET, "VAULT_CODE")).toBe(VAULT_CODE);
});

it("writes the text of the QR code without a web address", async () => {
  expect(await writeQrText(SECRET, 1)).toBe(
    "DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1",
  );
  // Nobody knows how many keys were before this one.
  expect(await writeQrText(SECRET, null)).toBe(
    "DV1:000G40R40M30E209185GR38E1W8124GKPKBN",
  );
});

it.each([0, -1, 0.5, Number.NaN])("refuses the key number %d", async (key) => {
  await expect(writeQrText(SECRET, key)).rejects.toThrow(
    /^This is no key number$/,
  );
});

it("refuses a secret with another length", async () => {
  const short = new Uint8Array(19);
  await expect(writeSecretText(short, "VAULT_CODE")).rejects.toThrow(
    /^This is no unlock secret$/,
  );
});

it("makes 20 random bytes that come back from their text", async () => {
  const secrets = Array.from({ length: 20 }, makeUnlockSecret);
  expect(new Set(secrets.map(String)).size).toBe(20);
  for (const secret of secrets) {
    expect(secret).toHaveLength(20);
    const text = await writeSecretText(secret, "RECOVERY_KEY");
    expect(text).toMatch(/^([0-9A-HJKMNP-TV-Z]{4}-){8}[0-9A-HJKMNP-TV-Z]{4}$/);
    expect(await readSecretText(text)).toEqual({
      mistake: null,
      secret,
      kind: "RECOVERY_KEY",
    });
  }
});

it.each([
  ["the vault code", VAULT_CODE, "VAULT_CODE"],
  ["the recovery key", RECOVERY_KEY, "RECOVERY_KEY"],
  ["small letters", RECOVERY_KEY.toLowerCase(), "RECOVERY_KEY"],
  ["O as 0", RECOVERY_KEY.replaceAll("0", "O"), "RECOVERY_KEY"],
  ["I as 1", RECOVERY_KEY.replaceAll("1", "I"), "RECOVERY_KEY"],
  ["l as 1", RECOVERY_KEY.replaceAll("1", "l"), "RECOVERY_KEY"],
  ["no hyphens", RECOVERY_KEY.replaceAll("-", ""), "RECOVERY_KEY"],
  ["long dashes", RECOVERY_KEY.replaceAll("-", "\u2013"), "RECOVERY_KEY"],
  ["longer dashes", VAULT_CODE.replaceAll("-", "\u2014"), "VAULT_CODE"],
  ["minus signs", RECOVERY_KEY.replaceAll("-", "\u2212"), "RECOVERY_KEY"],
  ["soft hyphens", RECOVERY_KEY.replaceAll("-", "\u00AD"), "RECOVERY_KEY"],
  ["invisible spaces", VAULT_CODE.replaceAll("-", "\u200B"), "VAULT_CODE"],
  [
    "spaces and line ends",
    ` ${RECOVERY_KEY.replaceAll("-", " \r\n\t")}\n`,
    "RECOVERY_KEY",
  ],
])("T-CRY-07 reads %s", async (_title, entered, kind) => {
  expect(await readSecretText(entered)).toEqual({
    mistake: null,
    secret: SECRET,
    kind,
  });
});

it.each([
  ["nothing", "", { mistake: "EMPTY" }],
  ["only spaces and hyphens", " - \n", { mistake: "EMPTY" }],
  [
    "U in group 4",
    RECOVERY_KEY.replace("E209", "E2U9"),
    { mistake: "WRONG_CHARACTER", group: 4 },
  ],
  [
    "a sign in the check group",
    RECOVERY_KEY.replace("PKBN", "PKB?"),
    { mistake: "WRONG_CHARACTER", group: 9 },
  ],
  [
    "a letter that becomes two capital letters",
    RECOVERY_KEY.replace("000G", "ßG"),
    { mistake: "WRONG_CHARACTER", group: 1 },
  ],
  ["no check group", FORM, { mistake: "NO_CHECK_GROUP" }],
  ["one group", "000G", { mistake: "TOO_SHORT", characters: 32 }],
  [
    "one character less",
    RECOVERY_KEY.slice(0, -1),
    { mistake: "TOO_SHORT", characters: 1 },
  ],
  [
    "two characters more",
    `${RECOVERY_KEY}00`,
    { mistake: "TOO_LONG", characters: 2 },
  ],
  [
    "one changed character",
    RECOVERY_KEY.replace("E209", "E208"),
    { mistake: "WRONG_CHECK_GROUP" },
  ],
  [
    "two swapped groups",
    RECOVERY_KEY.replace("000G-40R4", "40R4-000G"),
    { mistake: "WRONG_CHECK_GROUP" },
  ],
])("T-CRY-07 refuses %s", async (_title, entered, mistake) => {
  expect(await readSecretText(entered)).toEqual(mistake);
});

it("writes nothing to storage, address or clipboard", async () => {
  const store = vi.spyOn(Storage.prototype, "setItem");
  const push = vi.spyOn(history, "pushState");
  const replace = vi.spyOn(history, "replaceState");
  const write = vi.fn();
  vi.stubGlobal("navigator", { clipboard: { write, writeText: write } });
  const address = location.href;

  const text = await writeSecretText(makeUnlockSecret(), "RECOVERY_KEY");
  await readSecretText(text);
  await writeQrText(SECRET, 1);

  for (const call of [store, push, replace, write]) {
    expect(call).not.toHaveBeenCalled();
  }
  expect(location.href).toBe(address);
});
