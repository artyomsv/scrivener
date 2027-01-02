import { expect, me, signIn, test } from "../../fixtures/login.ts";

// "a logout in a new tab also empties the old tab" (logout.spec.ts) leaves the order of the two signs to the
// browser. Here it is fixed: the old tab first gets "ANONYMOUS" from the real service, and then the message.
test(
  "the old tab sees the end of the login before it hears of the logout, and says it",
  { tag: ["@pr", "@FR-01", "@NFR-67"] },
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    await page.goto("/settings/account");
    await expect(
      page.getByRole("link", { name: "Log out", exact: true }),
    ).toBeVisible();
    await expect(page.getByRole("main")).toContainText("Delete my account");
    // No other call of the old tab can hear it first.
    await page.route(/\/api\/(?:changes|account)(?:\?|$)/, () => undefined);

    const second = await page.context().newPage();
    // Without this answer, the app in the new tab sends no message.
    await second.route("**/api/me", () => undefined);
    await second.goto("/api/auth/logout");
    await second.goto("/privacy");
    expect((await me(page)).appState).toBe("ANONYMOUS");
    const tell = (type: string) =>
      second.evaluate((name) => {
        const channel = new BroadcastChannel("docvault");
        channel.postMessage({ type: name });
        channel.close();
      }, type);
    // After this one, a tab only asks GET /api/me.
    await tell("opened");
    await expect(page).toHaveURL(/\/welcome$/);
    const message = page
      .getByRole("paragraph")
      .filter({ hasText: "Your login ended." });
    await expect(message).toBeVisible();

    await tell("logged-out");
    // The next message proves that the old tab has heard the one before.
    await second.evaluate(() => {
      localStorage.setItem("docvault.theme", "dark");
    });
    await tell("preferences");
    await expect
      .poll(() =>
        page.evaluate(() => document.documentElement.dataset["theme"]),
      )
      .toBe("dark");
    await expect(message).toBeVisible();
    await page.reload();
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
    await expect(message).toHaveCount(0);
    await second.close();
  },
);
