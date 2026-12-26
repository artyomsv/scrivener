import { expectSignedIn, me, signIn } from "../../fixtures/login.ts";
import {
  addRecoveryKey,
  expect,
  lockInService,
  test,
} from "../../fixtures/vaultUser.ts";
import {
  newCodeField,
  press,
  showCode,
  stepHeading,
  turnOnSetup,
} from "./setup.ts";

// The first tests of the set-up and the unlock in which no answer of the service is a fake.

const KEY_STEP = "Your recovery key opens the vault if the code is lost";

test(
  "the real service takes the vault code of the set-up, and the code opens the vault again",
  { tag: ["@pr", "@no-repeat", "@FR-02", "@FR-17"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    await signIn(page, user);
    await turnOnSetup(page);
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
      await vaultCode.enter(field, "password app");
      await press(page, "Check the code");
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

    await test.step("the user locks the ready vault and opens it", async () => {
      await addRecoveryKey(page);
      expect((await me(page)).appState).toBe("OPEN");
      await page.goto("/");
      await press(page, "Lock now");
      await expect(page).toHaveURL(/\/unlock$/);
      await expect(page.getByRole("main")).toContainText(
        "You locked your vault.",
      );
      expect((await me(page)).appState).toBe("LOCKED");

      await vaultCode.enter(field, "password app");
      await press(page, "Unlock");
      await expectSignedIn(page, user);
      expect((await me(page)).appState).toBe("OPEN");
      expect(await vaultCode.places()).toEqual([]);
    });
  },
);
