import type { Locator, Page } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

export {
  KEY_CALLS,
  turnOnPages as turnOnSetup,
  useTestCode,
  VaultPaths,
} from "../../fixtures/vaultPaths.ts";

export function newCodeField(page: Page) {
  return page.getByLabel("New vault code", { exact: true });
}

/**
 * The pixels between the last text of the form and the bar with its button, as they stand in the window
 * now. Less than 0: the bar lies over the text.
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

export function stepHeading(page: Page, name: string) {
  return page.getByRole("heading", { level: 2, name, exact: true });
}

export async function press(page: Page, name: string): Promise<void> {
  await page.getByRole("button", { name, exact: true }).click();
}

/** From the first step to the code. */
export async function showCode(page: Page): Promise<void> {
  await press(page, "I have read this");
  await press(page, "Show my vault code");
  await expect(newCodeField(page)).toBeVisible();
}
