import {
  expect,
  expectStartPage,
  me,
  signIn,
  test,
} from "../../fixtures/login.ts";
import {
  askForThePage,
  pauseLoginService,
  resumeLoginService,
} from "../../fixtures/loginService.ts";

// Part 01, section 12.1. The login service is really away during the logout.

const LOGGED_OUT = "You are logged out of this app.";

/** The page asks up to three times before it shows a fault. */
const SLOW = { timeout: 20_000 };

test(
  "a logout while the login service is away ends the login of the app",
  { tag: ["@serial", "@FR-01", "@NFR-65"] },
  async ({ page, makeUser }) => {
    await askForThePage(page);
    await signIn(page, await makeUser("is set up"));
    await page.goto("/settings/account");
    const message = page
      .getByRole("paragraph")
      .filter({ hasText: LOGGED_OUT })
      .first();
    const login = page.getByRole("link", { name: "Log in" });

    await pauseLoginService();
    try {
      await page.getByRole("link", { name: "Log out", exact: true }).click();
      await expect(message).toBeVisible(SLOW);
      await expect(page).toHaveURL(/\/welcome$/);
    } finally {
      await resumeLoginService();
    }

    await page.getByRole("button", { name: "Try again" }).click();
    await expect(login).toBeVisible(SLOW);
    await expect(message).toBeVisible();
    expect((await me(page)).appState).toBe("ANONYMOUS");

    // What the message says: the login service still knows the user and asks for no password.
    await login.click();
    await expectStartPage(page);
    expect((await me(page)).appState).toBe("NO_VAULT");
  },
);
