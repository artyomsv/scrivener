import type { Page } from "@playwright/test";
import { expectSignedIn, me, signIn } from "../../fixtures/login.ts";
import { expectRefusal } from "../../fixtures/listeners.ts";
import { expect, lockInService, test } from "../../fixtures/vaultUser.ts";
import {
  hasFacts,
  keyFields,
  keySheet,
  newCodeField,
  press,
  printsOnlySheet,
  showCode,
  stepHeading,
  TESTED_CODE,
  turnOnSetup,
  useTestCode,
} from "./setup.ts";

// The first tests of the set-up and the unlock in which no answer of the service is a fake.

/** The code of this test comes from a secret that counts from here, so TESTED_CODE is another code. */
const FIRST_BYTE = 1;
const UNLOCK_KEY = /^\/api\/vault\/checks\/[0-9a-f-]{36}\/unlock-key$/;
const KEY_STEP = "Your recovery key opens the vault if the code is lost";

/** The service refuses a good code of another vault. */
async function enterOtherCode(
  page: Page,
  button: string,
  sentence: string,
): Promise<void> {
  const field = page.getByLabel("Vault code", { exact: true });
  await field.fill(TESTED_CODE);
  expectRefusal(page, { path: UNLOCK_KEY, status: 422 });
  await press(page, button);
  await expect(page.getByRole("main")).toContainText(sentence);
  await expect(field).toHaveValue("");
}

async function lock(page: Page): Promise<void> {
  await press(page, "Lock now");
  await expect(page).toHaveURL(/\/unlock$/);
  await expect(page.getByRole("main")).toContainText("You locked your vault.");
  expect((await me(page)).appState).toBe("LOCKED");
}

test(
  "the real service takes both keys of the set-up, and each one opens the vault again",
  { tag: ["@pr", "@no-repeat", "@FR-02", "@FR-03", "@FR-17"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    await signIn(page, user);
    await turnOnSetup(page);
    await useTestCode(page, FIRST_BYTE);
    const field = page.getByLabel("Vault code", { exact: true });

    await test.step("steps 1 to 3 save and test the code", async () => {
      await page.goto("/setup");
      await showCode(page);
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(
        stepHeading(page, "Enter the code that you saved"),
      ).toBeFocused();
      expect(await vaultCode.places()).toEqual([]);
      await enterOtherCode(
        page,
        "Check the code",
        "The code did not open the vault.",
      );
      await vaultCode.enter(field, "password app");
      await press(page, "Try again");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
      expect((await me(page)).appState).toBe("SETUP");
    });

    await test.step("the tested code goes on with a closed set-up", async () => {
      await lockInService(page);
      await page.reload();
      await expect(
        stepHeading(page, "Continue with your set-up"),
      ).toBeVisible();
      await vaultCode.enter(field, "password app");
      await press(page, "Unlock");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
    });

    await test.step("steps 4 to 6 save and test the recovery key", async () => {
      await press(page, "Show my recovery key");
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 1, ")).toBe(true);
      expect(await printsOnlySheet(page)).toBe(false);
      await page.emulateMedia({ media: "print" });
      expect(await printsOnlySheet(page)).toBe(true);
      await page.emulateMedia({ media: "screen" });
      await press(page, "I have the key on paper");
      await expect(
        stepHeading(page, "Type the key from the paper"),
      ).toBeFocused();
      expect(await vaultCode.places()).toEqual([]);
      await vaultCode.enterKey(keyFields(page), "typing");
      await press(page, "Check the key");
      await expect(
        stepHeading(
          page,
          "If you lose all keys, the data is gone. We cannot help.",
        ),
      ).toBeFocused();
      await page
        .getByRole("checkbox", { name: "I understand this" })
        .press("Space");
      await press(page, "Open my vault");
      await expectSignedIn(page, user);
      expect((await me(page)).appState).toBe("OPEN");
    });

    for (const which of ["first", "newest"] as const) {
      await test.step(`the ${which} key opens the locked vault`, async () => {
        await lock(page);
        await enterOtherCode(
          page,
          "Unlock",
          "This key does not open your vault.",
        );
        await vaultCode.enter(field, "password app", which);
        await press(page, "Unlock");
        await expectSignedIn(page, user);
        expect((await me(page)).appState).toBe("OPEN");
        expect(await vaultCode.places()).toEqual([]);
      });
    }
  },
);
