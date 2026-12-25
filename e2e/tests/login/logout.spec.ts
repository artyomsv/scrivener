import { expect, me, signIn, test } from "../../fixtures/login.ts";

test(
  "Log out ends the login, and the welcome page says it once",
  { tag: ["@pr", "@FR-01", "@NFR-65"] },
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    // A user without a vault can open this page, and it has the navigation.
    await page.goto("/settings/account");
    await page.getByRole("link", { name: "Log out", exact: true }).click();
    await expect(page).toHaveURL(/\/welcome$/);
    const message = page
      .getByRole("paragraph")
      .filter({ hasText: "You are logged out." });
    await expect(message).toBeVisible();
    expect((await me(page)).appState).toBe("ANONYMOUS");
    expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
    await page.reload();
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
    await expect(message).toHaveCount(0);
  },
);
