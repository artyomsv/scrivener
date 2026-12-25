import { expect, me, signIn, test } from "../../fixtures/login.ts";
import {
  newCodeField,
  press,
  showCode,
  stepHeading,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

test(
  "the set-up makes a vault in the service, and without the flag it is not ready",
  { tag: ["@pr", "@FR-02"] },
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    await page.goto("/setup");
    await expect(page.getByRole("main")).toContainText(
      "This page is not ready yet.",
    );

    // The service has no path for the method yet (E10-09).
    await new VaultPaths().start(page, true);
    await turnOnSetup(page);
    await useTestCode(page);
    await page.reload();
    await showCode(page);
    await expect(newCodeField(page)).toHaveValue(/^000G-40R4-/);
    expect((await me(page)).appState).toBe("SETUP");

    // The real vault has no method, so the next try uses it again and does not make a second one.
    await page.reload();
    await expect(
      stepHeading(page, "Save the code that opens your vault"),
    ).toBeVisible();
    await expect(newCodeField(page)).toHaveCount(0);
    await press(page, "Show my vault code");
    await expect(newCodeField(page)).toHaveValue(/^000G-40R4-/);
    await page.reload();
    await expect(newCodeField(page)).toHaveCount(0);
  },
);
