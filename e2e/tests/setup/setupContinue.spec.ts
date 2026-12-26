import type { Page } from "@playwright/test";
import { me, signIn, signInAgain } from "../../fixtures/login.ts";
import { expectRefusal } from "../../fixtures/listeners.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  hasFacts,
  keyFields,
  keySheet,
  newCodeField,
  press,
  showCode,
  stepHeading,
  turnOnSetup,
} from "./setup.ts";

// Each row of the table in part 01, section 9.1, with the real service: a stop, and what comes next time.

const SAVE = "Save the code that opens your vault";
const GONE = "Your code cannot be shown again";
const ENTER = "Enter the code that you saved";
const CONTINUE = "Continue with your set-up";
const KEY_STEP = "Your recovery key opens the vault if the code is lost";
const TYPE = "Type the key from the paper";
const CHECKS = /^\/api\/vault\/checks$/;
const UNLOCK_KEY = /^\/api\/vault\/checks\/[0-9a-f-]{36}\/unlock-key$/;

async function comeBack(page: Page, heading: string): Promise<void> {
  await page.reload();
  await expect(stepHeading(page, heading)).toBeVisible();
}

test(
  "a stop after each step goes on at the right step, and an untested code or key is of no use",
  { tag: ["@pr", "@no-repeat", "@FR-11", "@FR-03"] },
  async ({ page, makeUser, vaultCode }) => {
    test.slow();
    const user = await makeUser("is set up");
    await signIn(page, user);
    await turnOnSetup(page);
    const field = page.getByLabel("Vault code", { exact: true });
    const main = page.getByRole("main");

    await test.step("a code that was only shown is gone, and the empty vault stays", async () => {
      await page.goto("/setup");
      await showCode(page);
      await vaultCode.readFrom(newCodeField(page));
      await comeBack(page, GONE);
      expect(await vaultCode.isShown()).toBe(false);
      await press(page, "Start again");
      await expect(stepHeading(page, SAVE)).toBeFocused();
      await comeBack(page, SAVE);
    });

    await test.step("after a logout, a saved code without a test opens nothing", async () => {
      await press(page, "Show my vault code");
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(stepHeading(page, ENTER)).toBeFocused();
      await press(page, "Stop and continue later");
      await page
        .getByRole("dialog")
        .getByRole("link", { name: "Log out", exact: true })
        .click();
      await expect(page).toHaveURL(/\/welcome$/);
      await expect(main).toContainText("You are logged out.");
      expect((await me(page)).appState).toBe("ANONYMOUS");

      await signInAgain(page, user, "/setup");
      await expect(stepHeading(page, ENTER)).toBeVisible();
      await vaultCode.enter(field, "password app");
      expectRefusal(page, { path: CHECKS, status: 423 });
      await press(page, "Check the code");
      await expect(
        stepHeading(page, "Your session ended for safety"),
      ).toBeFocused();
      await press(page, "Start again");
      await expect(stepHeading(page, SAVE)).toBeFocused();
    });

    await test.step("a saved code goes on with its test while the session is open", async () => {
      await press(page, "Show my vault code");
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(stepHeading(page, ENTER)).toBeFocused();
      await comeBack(page, ENTER);
      await vaultCode.enter(field, "password app");
      await press(page, "Check the code");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
    });

    await test.step("a tested code stays", async () => {
      await comeBack(page, CONTINUE);
      await vaultCode.enter(field, "password app");
      await press(page, "Unlock");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
    });

    // The page showed three codes. The last one is the tested one, and the two keys come after it.
    const [testedCode, oldKey] = [2, 3];

    await test.step("a reload in step 5 gives a new recovery key", async () => {
      await press(page, "Show my recovery key");
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 1, ")).toBe(true);
      await press(page, "I have the key on paper");
      await expect(stepHeading(page, TYPE)).toBeFocused();
      await comeBack(page, CONTINUE);
      await vaultCode.enter(field, "password app", testedCode);
      await press(page, "Unlock");
      await press(page, "Show my recovery key");
      const dialog = page.getByRole("dialog");
      await vaultCode.enter(
        dialog.getByLabel("Vault code", { exact: true }),
        "password app",
        testedCode,
      );
      await dialog
        .getByRole("button", { name: "Confirm", exact: true })
        .click();
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 2, ")).toBe(true);
      await press(page, "I have the key on paper");
    });

    await test.step("the old key does not pass, and the new one ends the set-up", async () => {
      await vaultCode.enterKey(keyFields(page), "paste", oldKey);
      expectRefusal(page, { path: UNLOCK_KEY, status: 422 });
      await press(page, "Check the key");
      await expect(main).toContainText("The key did not open the vault.");
      await vaultCode.enterKey(keyFields(page), "paste");
      await press(page, "Try again");
      await expect(stepHeading(page, /^If you lose all keys/)).toBeFocused();
      expect((await me(page)).appState).toBe("OPEN");
      // The vault is ready and open, so nothing of the set-up comes back.
      await page.reload();
      await expect(page).toHaveURL(/:\d+\/$/);
      await page.goto("/setup");
      await expect(page).toHaveURL(/:\d+\/$/);
    });
  },
);
