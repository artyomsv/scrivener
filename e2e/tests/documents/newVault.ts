import type { Page } from "@playwright/test";
import {
  expectSignedIn,
  type LoginLanguage,
  signIn,
} from "../../fixtures/login.ts";
import type { TestUser } from "../../fixtures/users.ts";
import type { VaultCode } from "../../fixtures/vaultCode.ts";
import { expect } from "../../fixtures/vaultUser.ts";
import { press, stepHeading } from "../setup/setup.ts";

/** What a person presses and reads in the set-up (part 08, page P02). */
const WORDS = {
  en: {
    read: "I have read this",
    showCode: "Show my vault code",
    newCode: "New vault code",
    codeSaved: "I have saved the code",
    enterCode: "Enter the code that you saved",
    code: "Vault code",
    checkCode: "Check the code",
    showKey: "Show my recovery key",
    key: "Recovery key",
    keyOnPaper: "I have the key on paper",
    typeKey: "Type the key from the paper",
    checkKey: "Check the key",
    understood: "I understand this",
    openVault: "Open my vault",
  },
  de: {
    read: "Ich habe das gelesen",
    showCode: "Meinen Tresorcode anzeigen",
    newCode: "Neuer Tresorcode",
    codeSaved: "Ich habe den Code gespeichert",
    enterCode: "Geben Sie den gespeicherten Code ein",
    code: "Tresorcode",
    checkCode: "Code prüfen",
    showKey: "Meinen Wiederherstellungsschlüssel anzeigen",
    // The word on the page can hold signs where a line may break.
    key: /^Wieder\u00AD?herstellungs\u00AD?schlüssel$/,
    keyOnPaper: "Ich habe den Schlüssel auf Papier",
    typeKey: "Geben Sie den Schlüssel vom Papier ein",
    checkKey: "Schlüssel prüfen",
    understood: "Ich habe das verstanden",
    openVault: "Meinen Tresor öffnen",
  },
} as const;

/** Steps 1 to 5 of part 01, section 9, from the first page of the set-up. The vault code is tested. */
export async function saveNewCode(
  page: Page,
  vaultCode: VaultCode,
  language: LoginLanguage = "en",
): Promise<void> {
  const words = WORDS[language];
  await press(page, words.read);
  await press(page, words.showCode);
  await vaultCode.readFrom(page.getByLabel(words.newCode, { exact: true }));
  await press(page, words.codeSaved);
  await expect(stepHeading(page, words.enterCode)).toBeFocused();
  await vaultCode.enter(
    page.getByLabel(words.code, { exact: true }),
    "password app",
  );
  await press(page, words.checkCode);
}

/** Steps 6 and 7. The key is in the fields, and "checkKey" sends it. */
export async function typeNewKey(
  page: Page,
  vaultCode: VaultCode,
  language: LoginLanguage = "en",
): Promise<void> {
  const words = WORDS[language];
  await press(page, words.showKey);
  await vaultCode.readSheet(
    page.getByRole("region", { name: words.key, exact: true }),
  );
  await press(page, words.keyOnPaper);
  await expect(stepHeading(page, words.typeKey)).toBeFocused();
  await vaultCode.enterKey(
    page
      .getByRole("group", { name: words.key, exact: true })
      .getByRole("textbox"),
    "paste",
  );
}

export async function checkKey(
  page: Page,
  language: LoginLanguage = "en",
): Promise<void> {
  await press(page, WORDS[language].checkKey);
}

/** The user logs in and goes through the whole set-up. After it the vault is open and empty. */
export async function makeVault(
  page: Page,
  user: TestUser,
  vaultCode: VaultCode,
  language: LoginLanguage = "en",
): Promise<void> {
  const words = WORDS[language];
  await signIn(page, user, language);
  await saveNewCode(page, vaultCode, language);
  await typeNewKey(page, vaultCode, language);
  await checkKey(page, language);
  await page.getByRole("checkbox", { name: words.understood }).press("Space");
  await press(page, words.openVault);
  await expectSignedIn(page, user);
}
