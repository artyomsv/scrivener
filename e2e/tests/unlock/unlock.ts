import type { Locator, Page } from "@playwright/test";
import { turnOnPages, VaultPaths } from "../../fixtures/vaultPaths.ts";

/** V10 of part 01, section 21.2. The secret counts from 0, so nobody can use it. */
export const TEST_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

export const TOO_MANY = {
  code: "too_many_requests",
  status: 429,
  retryAfter: 240,
};

/** The unlock page of a user with a locked vault. */
export async function openUnlock(page: Page): Promise<VaultPaths> {
  const paths = new VaultPaths();
  paths.lock();
  await paths.start(page);
  await turnOnPages(page);
  await page.goto("/unlock");
  return paths;
}

export function codeField(page: Page, name = "Vault code"): Locator {
  return page.getByLabel(name, { exact: true });
}

export async function enterTestCode(field: Locator): Promise<void> {
  await field.fill(TEST_CODE);
  await field.press("Enter");
}
