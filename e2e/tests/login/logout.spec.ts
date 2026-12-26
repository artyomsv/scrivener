import { expect, me, signIn, test } from "../../fixtures/login.ts";

const WANTED = "/documents/00000000-0000-4000-8000-000000000000";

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
    // The login service has answered, so its login is over too and nothing more is to say.
    await expect(
      page.getByRole("paragraph").filter({ hasText: "may still be open" }),
    ).toHaveCount(0);
    expect((await me(page)).appState).toBe("ANONYMOUS");
    expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
    await page.reload();
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
    await expect(message).toHaveCount(0);
  },
);

test(
  "after a logout, the next login in this tab opens the home page, and another tab leaves too",
  { tag: ["@pr", "@no-repeat", "@FR-01", "@NFR-67"] },
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    await page.goto("/settings/account");
    const second = await page.context().newPage();
    await second.goto("/settings/account");
    await expect(
      second.getByRole("link", { name: "Log out", exact: true }),
    ).toBeVisible();
    await page.evaluate((path) => {
      sessionStorage.setItem("docvault.return", path);
    }, WANTED);

    await page.getByRole("link", { name: "Log out", exact: true }).click();
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(second).toHaveURL(/\/welcome$/);
    await expect(second.getByText("Your login ended.")).toBeVisible();
    for (const tab of [page, second]) {
      expect(
        await tab.evaluate(() => sessionStorage.getItem("docvault.return")),
      ).toBeNull();
    }
    // Waits for the home page. With the old path, this user would come to the set-up.
    await signIn(page, await makeUser("is set up"));
    await expect(page).toHaveURL((url) => url.pathname === "/");
  },
);
