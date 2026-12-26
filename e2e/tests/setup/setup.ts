import type { Locator, Page } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

export {
  KEY_CALLS,
  makeFaults,
  turnOnPages as turnOnSetup,
  useTestCode,
  VaultPaths,
} from "../../fixtures/vaultPaths.ts";

export function newCodeField(page: Page) {
  return page.getByLabel("New vault code", { exact: true });
}

/**
 * The pixels between the last text of the form and the bar with its button, as they stand in the window
 * now. Less than 0: the bar lies over the text, and that is a fault.
 */
export function roomAboveBar(field: Locator): Promise<number> {
  return field.evaluate((input: HTMLInputElement) => {
    const [fields, bar] = input.form?.children ?? [];
    if (fields === undefined || bar === undefined) {
      throw new Error("The form has another build.");
    }
    const ends = [...fields.children].map(
      (part) => part.getBoundingClientRect().bottom,
    );
    return bar.getBoundingClientRect().top - Math.max(...ends);
  });
}

export function stepHeading(page: Page, name: string | RegExp) {
  return page.getByRole("heading", { level: 2, name, exact: true });
}

export async function press(page: Page, name: string): Promise<void> {
  await page.getByRole("button", { name, exact: true }).click();
}

/** V10 of part 01, section 21.2. The secret counts from 0, so nobody can use it. */
export const TESTED_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

/** Enters the tested code of a user who comes back. The fake service takes each valid one. */
export async function openVault(page: Page): Promise<void> {
  const field = page.getByLabel(/^(?:Vault code|Tresorcode)$/);
  await field.fill(TESTED_CODE);
  await field.press("Enter");
}

/** The recovery key of the same secret (V12). */
export const TESTED_KEY = TESTED_CODE.replace("FVAM", "PKBN");

/** The 9 fields for the key from the paper. */
export function keyFields(page: Page) {
  return page
    .getByRole("group", { name: "Recovery key", exact: true })
    .getByRole("textbox");
}

/** From the button for the key to its test. */
export async function openKeyCheck(page: Page): Promise<void> {
  await press(page, "Show my recovery key");
  await press(page, "I have the key on paper");
  await expect(stepHeading(page, "Type the key from the paper")).toBeVisible();
}

export function keySheet(page: Page) {
  return page.getByRole("region", { name: "Recovery key", exact: true });
}

/** From the first step to the code. */
export async function showCode(page: Page): Promise<void> {
  await press(page, "I have read this");
  await press(page, "Show my vault code");
  await expect(newCodeField(page)).toBeVisible();
}

/** True or false, because the message of a red "expect" would hold the key. */
export function printsOnlySheet(page: Page): Promise<boolean> {
  return keySheet(page).evaluate(
    (sheet: HTMLElement) =>
      sheet.innerText.length > 0 &&
      document.body.innerText.trim() === sheet.innerText.trim(),
  );
}

/** True or false, because the message of a red "expect" would hold the key. */
export function hasFacts(page: Page, facts: string): Promise<boolean> {
  return keySheet(page).evaluate(
    (sheet: HTMLElement, wanted) => sheet.innerText.includes(wanted),
    facts,
  );
}

/** The end of a saved recovery key needs the vault code once more. */
export async function confirmNewKey(page: Page): Promise<void> {
  const field = page
    .getByRole("dialog", { name: "Confirm with your key", exact: true })
    .getByLabel("Vault code", { exact: true });
  await field.fill(TESTED_CODE);
  await field.press("Enter");
}
