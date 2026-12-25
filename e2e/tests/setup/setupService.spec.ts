import { mergeTests } from "@playwright/test";
import { expect, me, signIn, test as withUsers } from "../../fixtures/login.ts";
import { test as withCode } from "../../fixtures/vaultCode.ts";
import {
  newCodeField,
  press,
  showCode,
  stepHeading,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

const test = mergeTests(withUsers, withCode);

test(
  "the set-up makes a vault in the service, and without the flag it is not ready",
  { tag: ["@pr", "@FR-02", "@FR-11"] },
  async ({ page, makeUser, vaultCode }) => {
    await signIn(page, await makeUser("is set up"));
    await page.goto("/setup");
    await expect(page.getByRole("main")).toContainText(
      "This page is not ready yet.",
    );

    // The service has no path for the method yet (E10-09).
    await new VaultPaths().start(page, true);
    await turnOnSetup(page);
    await page.reload();
    await showCode(page);
    await vaultCode.readFrom(newCodeField(page));
    expect((await me(page)).appState).toBe("SETUP");

    // The real vault has no method, so the next try uses it again and does not make a second one.
    await page.reload();
    await expect(
      stepHeading(page, "Save the code that opens your vault"),
    ).toBeVisible();
    await expect(newCodeField(page)).toHaveCount(0);
    await press(page, "Show my vault code");
    await vaultCode.readFrom(newCodeField(page));
    await page.reload();
    await expect(newCodeField(page)).toHaveCount(0);
  },
);
