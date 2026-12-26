import { expect, me, signIn, test } from "../../fixtures/login.ts";
import {
  newCodeField,
  press,
  showCode,
  stepHeading,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

test(
  "the set-up makes a vault in the service",
  { tag: ["@pr", "@FR-02"] },
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));

    // Only the method is a fake, so the vault in the service stays without one.
    await new VaultPaths().start(page, true);
    await useTestCode(page);
    await page.goto("/setup");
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
    await expect(newCodeField(page)).toBeVisible();
  },
);
