import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { breakLoginService, openWithReason } from "./welcome.ts";

// The reference has no picture of this state. So the page stands beside the usual welcome page.

test(
  "T-REF-01 a logout without the login service beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await breakLoginService(page);
    await openWithReason(page, "LOGGED_OUT");
    await expect(page.getByRole("button", { name: "Try again" })).toBeVisible();
    await expect(
      page
        .getByRole("paragraph")
        .filter({ hasText: "You are logged out of this app." })
        .first(),
    ).toBeVisible();
    expect(
      await compareWithReference(page, "p01", "ready", "logged-out-down"),
    ).toEqual([
      "reference-p01-logged-out-down-desktop-light.png",
      "reference-p01-logged-out-down-desktop-dark.png",
      "reference-p01-logged-out-down-phone-light.png",
    ]);
  },
);
