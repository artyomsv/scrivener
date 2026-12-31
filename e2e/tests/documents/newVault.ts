import type { Page } from "@playwright/test";
import { expectSignedIn, signIn } from "../../fixtures/login.ts";
import type { TestUser } from "../../fixtures/users.ts";
import type { VaultCode } from "../../fixtures/vaultCode.ts";
import { expect } from "../../fixtures/vaultUser.ts";
import {
  keyFields,
  keySheet,
  newCodeField,
  press,
  showCode,
  stepHeading,
} from "../setup/setup.ts";

/** The user logs in and goes through the whole set-up. After it the vault is open and empty. */
export async function makeVault(
  page: Page,
  user: TestUser,
  vaultCode: VaultCode,
): Promise<void> {
  await signIn(page, user);
  await showCode(page);
  await vaultCode.readFrom(newCodeField(page));
  await press(page, "I have saved the code");
  await expect(
    stepHeading(page, "Enter the code that you saved"),
  ).toBeFocused();
  await vaultCode.enter(
    page.getByLabel("Vault code", { exact: true }),
    "password app",
  );
  await press(page, "Check the code");
  await press(page, "Show my recovery key");
  await vaultCode.readSheet(keySheet(page));
  await press(page, "I have the key on paper");
  await expect(stepHeading(page, "Type the key from the paper")).toBeFocused();
  await vaultCode.enterKey(keyFields(page), "paste");
  await press(page, "Check the key");
  await page
    .getByRole("checkbox", { name: "I understand this" })
    .press("Space");
  await press(page, "Open my vault");
  await expectSignedIn(page, user);
}
