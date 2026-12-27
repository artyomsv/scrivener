import type { Page } from "@playwright/test";
import { target } from "../../target.ts";
import { expectSignedIn, me, signIn } from "../../fixtures/login.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  keyFields,
  keySheet,
  newCodeField,
  press,
  showCode,
  stepHeading,
} from "../setup/setup.ts";
import { codeField, openKeyFields } from "./unlock.ts";

/**
 * The browser keeps nothing of the app, as a new one. The login service still knows the user, because it
 * takes a one-time code only once.
 */
async function forgetApp(page: Page): Promise<void> {
  // This page asks the server nothing. Another one polls, and without its cookie the poll gets an error.
  await page.goto("/privacy");
  await page.evaluate(() => {
    localStorage.clear();
    sessionStorage.clear();
  });
  const { hostname } = new URL(target.baseUrl);
  await page.context().clearCookies({ domain: hostname });
  expect((await me(page)).appState).toBe("ANONYMOUS");
}

test(
  "T-VCO-03 the recovery key alone opens the vault in a new browser",
  { tag: ["@pr", "@no-repeat", "@FR-14"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");

    await test.step("the user makes both keys", async () => {
      await signIn(page, user);
      await showCode(page);
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      // The step before also has an element with the name "Vault code".
      await expect(
        stepHeading(page, "Enter the code that you saved"),
      ).toBeFocused();
      await vaultCode.enter(codeField(page), "password app");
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

    await test.step("a new login has no open vault", async () => {
      await forgetApp(page);
      await page.goto("/api/auth/login");
      await expect(page).toHaveURL(/\/unlock$/);
      expect((await me(page)).appState).toBe("LOCKED");
    });

    await vaultCode.enterKey(await openKeyFields(page), "typing");
    await press(page, "Unlock with the recovery key");
    await expectSignedIn(page, user);
    expect((await me(page)).appState).toBe("OPEN");
    expect(await vaultCode.places()).toEqual([]);
  },
);
