import { expectSignedIn, me, signIn } from "../../fixtures/login.ts";
import { expect, lockInService, test } from "../../fixtures/vaultUser.ts";
import {
  keyFields,
  keySheet,
  newCodeField,
  press,
  showCode,
  stepHeading,
} from "../setup/setup.ts";

test(
  "a new name of a key is stored, and a locked vault shows no name",
  { tag: ["@pr", "@no-repeat", "@FR-13"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    const main = page.getByRole("main");

    await test.step("the user makes both keys", async () => {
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
      await expect(
        stepHeading(page, "Type the key from the paper"),
      ).toBeFocused();
      await vaultCode.enterKey(keyFields(page), "paste");
      await press(page, "Check the key");
      await page
        .getByRole("checkbox", { name: "I understand this" })
        .press("Space");
      await press(page, "Open my vault");
      await expectSignedIn(page, user);
    });

    await test.step("the recovery key gets a name", async () => {
      await page.goto("/settings/keys");
      await page.getByRole("button", { name: /^Recovery key no\. 1/ }).click();
      await press(page, "Give it a name");
      await page.getByRole("textbox", { name: /^Name/ }).fill("TEST drawer");
      await press(page, "Save");
      await expect(
        page.getByRole("button", { name: "Change the name", exact: true }),
      ).toBeFocused();
      await page.reload();
      await expect(
        page.getByRole("button", { name: /^Recovery key no\. 1 ?TEST drawer/ }),
      ).toBeVisible();
      // Only the name of the page and of the app.
      await expect(page).toHaveTitle(/^Keys - \w+$/);
    });

    await test.step("the locked page shows kinds and states only", async () => {
      await lockInService(page);
      await page.reload();
      await expect(main).toContainText("Unlock to see names and change keys.");
      expect((await me(page)).appState).toBe("LOCKED");
      await expect(main).toContainText("Recovery key");
      await expect(main).not.toContainText("TEST drawer");
      await expect(main).not.toContainText("no. 1");
    });
    expect(await vaultCode.places()).toEqual([]);
  },
);
