import { expect, test } from "../../fixtures/listeners.ts";
import {
  askForThePage,
  pauseLoginService,
  resumeLoginService,
} from "../../fixtures/loginService.ts";

// P01 and the service together, with a Keycloak that is really away (part 01, section 12).

const DOWN = "The login service does not answer.";

/** The page asks up to three times before it shows a fault. */
const SLOW = { timeout: 20_000 };

test(
  "a login while the login service is away ends on the welcome page",
  { tag: ["@serial", "@FR-01", "@NFR-65"] },
  async ({ page }) => {
    await askForThePage(page);
    await page.goto("/welcome");
    const login = page.getByRole("link", { name: "Log in" });
    const again = page.getByRole("button", { name: "Try again" });
    const message = page
      .getByRole("paragraph")
      .filter({ hasText: DOWN })
      .first();
    await expect(login).toBeVisible();
    await expect(message).toHaveCount(0);

    await pauseLoginService();
    try {
      await login.click();
      await expect(message).toBeVisible(SLOW);
      await expect(page).toHaveURL(/\/welcome$/);
      await expect(again).toBeVisible();
      await expect(login).toHaveCount(0);
    } finally {
      await resumeLoginService();
    }

    await again.click();
    await expect(login).toBeVisible(SLOW);
    await expect(message).toHaveCount(0);
    await login.click();
    await expect(page.getByLabel("Password", { exact: true })).toBeEditable(
      SLOW,
    );
  },
);
