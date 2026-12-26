import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/vaultCode.ts";
import {
  confirmNewKey,
  KEY_CALLS,
  keyFields,
  keySheet,
  openVault,
  press,
  stepHeading,
  TESTED_KEY,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

const CONTINUE = "Continue with your set-up";
const SHOW = "Show my recovery key";
const DONE = "I have the key on paper";
const TYPE = "Type the key from the paper";
const WARNING = "If you lose all keys, the data is gone. We cannot help.";
const TAGS = ["@pr", "@no-repeat"];

async function openKeyStep(page: Page): Promise<VaultPaths> {
  const paths = new VaultPaths();
  paths.save("ACTIVE");
  await paths.start(page);
  await turnOnSetup(page);
  await page.goto("/setup");
  await openVault(page);
  await expect(page.getByRole("button", { name: SHOW })).toBeVisible();
  return paths;
}

test(
  "T-VCO-05 the typed key ends the set-up, with the keyboard only",
  { tag: [...TAGS, "@FR-03"] },
  async ({ page, vaultCode }) => {
    const paths = await openKeyStep(page);
    await press(page, SHOW);
    await vaultCode.readSheet(keySheet(page));
    await press(page, DONE);
    await expect(stepHeading(page, TYPE)).toBeFocused();
    for (const field of await keyFields(page).all()) {
      await expect(field).toHaveValue("");
    }
    expect(await vaultCode.places()).toEqual([]);
    paths.calls.length = 0;

    await page.keyboard.press("Tab");
    await expect(keyFields(page).first()).toBeFocused();
    await vaultCode.enterKey(keyFields(page), "typing");
    expect(await vaultCode.places()).toEqual(["field"]);
    await expect(keyFields(page).last()).toBeFocused();
    await page.keyboard.press("Enter");

    await expect(stepHeading(page, WARNING)).toBeFocused();
    expect(paths.recoveryKey).toBe("ACTIVE");
    expect(paths.calls).toEqual(KEY_CALLS);
    expect(await vaultCode.places()).toEqual([]);

    await page.keyboard.press("Tab");
    await page.keyboard.type("TEST place");
    await page.keyboard.press("Tab");
    await page.keyboard.press("Space");
    await expect(page.getByRole("checkbox")).toBeChecked();
    await page.keyboard.press("Tab");
    await page.keyboard.press("Enter");
    await expect(page).toHaveURL(/:\d+\/$/);
    expect(paths.calls).toEqual(KEY_CALLS);
    // The set-up does not start again.
    await page.goto("/setup");
    await expect(page).toHaveURL(/:\d+\/$/);
  },
);

test(
  "T-VCO-05 another key does not pass, and a new one replaces it",
  { tag: [...TAGS, "@FR-03"] },
  async ({ page, vaultCode }) => {
    const paths = await openKeyStep(page);
    await press(page, SHOW);
    await vaultCode.readSheet(keySheet(page));
    await press(page, DONE);
    await expect(stepHeading(page, TYPE)).toBeFocused();
    // The key of the test values: a good one, but not of this vault.
    await keyFields(page).first().focus();
    await page.keyboard.type(TESTED_KEY);
    await press(page, "Check the key");
    await expect(page.getByRole("main")).toContainText(
      "The key did not open the vault. It is not used.",
    );
    await expect(keyFields(page).first()).toBeFocused();
    await expect(keyFields(page).first()).toHaveValue("");
    expect(paths.recoveryKey).toBe("ENROLLED");

    await press(page, "Make a new key");
    await press(page, SHOW);
    await confirmNewKey(page);
    await vaultCode.readSheet(keySheet(page));
    await press(page, DONE);
    await expect(stepHeading(page, TYPE)).toBeFocused();
    await vaultCode.enterKey(keyFields(page), "paste");
    await press(page, "Check the key");
    await expect(stepHeading(page, WARNING)).toBeFocused();
    expect(await vaultCode.places()).toEqual([]);
  },
);

test(
  "a tab with an old key does not ask for its paper",
  { tag: [...TAGS, "@FR-03"] },
  async ({ page, vaultCode }) => {
    await openKeyStep(page);
    await press(page, SHOW);
    await vaultCode.readSheet(keySheet(page));

    const other = await page.context().newPage();
    await other.goto("/setup");
    await openVault(other);
    await press(other, SHOW);
    await confirmNewKey(other);
    await expect(keySheet(other)).toBeVisible();
    await other.close();

    await press(page, DONE);
    await expect(stepHeading(page, CONTINUE)).toBeFocused();
    await expect(page.getByRole("main")).toContainText(
      "The vault has changed.",
    );
    expect(await vaultCode.isShown()).toBe(false);
  },
);
