import {
  codeOf,
  expect,
  expectSignedIn,
  me,
  sendCode,
  sendPassword,
  signIn,
  test,
} from "../../fixtures/login.ts";

test.beforeEach(({ context }, info) => {
  context.on("response", (response) => {
    if (response.status() < 400) return;
    const { pathname } = new URL(response.url());
    const at = new URL(response.frame().url()).pathname;
    console.log(`SEEN ${String(response.status())} ${pathname} asked at ${at} in line ${String(info.line)}`);
  });
});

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
    for (const tab of [page, second]) {
      await tab.evaluate((path) => {
        sessionStorage.setItem("docvault.return", path);
      }, WANTED);
    }

    await page.getByRole("link", { name: "Log out", exact: true }).click();
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(second).toHaveURL(/\/welcome$/);
    await expect(
      second.getByRole("paragraph").filter({ hasText: "Your login ended." }),
    ).toBeVisible();
    for (const tab of [page, second]) {
      expect(
        await tab.evaluate(() => sessionStorage.getItem("docvault.return")),
      ).toBeNull();
    }
    await second.close();
    const user = await makeUser("is set up");
    await sendPassword(page, user);
    // A new user has no vault and would come to the set-up from each page. With an open vault, the home
    // page and the old path are two different pages. Not before the login: it starts on the welcome page.
    await page.context().route("**/api/me", (route) =>
      route.fulfill({
        json: { appState: "OPEN", roles: [], version: "TEST-0.0.1" },
      }),
    );
    // The real service would say that this user has no vault.
    await page.context().route(/\/api\/changes(?:\?|$)/, (route) =>
      route.fulfill({
        json: { cursor: "TEST-1", reset: false, appState: "OPEN", items: [] },
      }),
    );
    await sendCode(page, codeOf(user));
    await expectSignedIn(page, user);
    await expect(
      page.getByRole("heading", { level: 1, name: "Home", exact: true }),
    ).toBeVisible();
    await expect(page).toHaveURL((url) => url.pathname === "/");
  },
);

test(
  "a tab that heard a logout asks for no changes while the logout still runs",
  { tag: ["@pr", "@no-repeat", "@FR-01", "@NFR-67"] },
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    await page.goto("/settings/account");
    const second = await page.context().newPage();
    await second.goto("/settings/account");
    const link = page.getByRole("link", { name: "Log out", exact: true });
    await expect(link).toBeVisible();
    await expect(
      second.getByRole("link", { name: "Log out", exact: true }),
    ).toBeVisible();
    const { promise, resolve } = Promise.withResolvers<undefined>();
    await page.route("**/api/auth/logout", async (route) => {
      await promise;
      await route.continue();
    });
    const polls: string[] = [];
    second.on("request", (request) => {
      const { pathname } = new URL(request.url());
      const isWelcome = new URL(second.url()).pathname === "/welcome";
      if (isWelcome && pathname === "/api/changes") polls.push(pathname);
    });
    const click = link.click();
    await expect(
      second.getByRole("paragraph").filter({ hasText: "Your login ended." }),
    ).toBeVisible();
    // The login is not over yet, so the service still names a user.
    expect((await me(second)).appState).toBe("NO_VAULT");
    resolve(undefined);
    await click;
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(second).toHaveURL(/\/welcome$/);
    expect(polls).toEqual([]);
    await second.close();
  },
);

test(
  "a logout in a new tab also empties the old tab",
  { tag: ["@pr", "@no-repeat", "@FR-01", "@NFR-67"] },
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    await page.goto("/settings/account");
    const opened = page.context().waitForEvent("page");
    // The app cannot stop this click, so the old tab hears of the logout only from the new one.
    await page
      .getByRole("link", { name: "Log out", exact: true })
      .click({ button: "middle" });
    await expect(await opened).toHaveURL(/\/welcome$/);
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(
      page.getByRole("paragraph").filter({ hasText: "Your login ended." }),
    ).toBeVisible();
  },
);

test("TRIAL a poll of the other tab that arrives after the end of the login", async ({ page, makeUser }) => {
  await signIn(page, await makeUser("is set up"));
  await page.goto("/settings/account");
  const second = await page.context().newPage();
  await second.goto("/settings/account");
  const link = page.getByRole("link", { name: "Log out", exact: true });
  await expect(link).toBeVisible();
  await expect(second.getByRole("link", { name: "Log out", exact: true })).toBeVisible();
  const ready = Promise.withResolvers<undefined>();
  const over = Promise.withResolvers<undefined>();
  await page.route("**/api/auth/logout", async (route) => {
    await ready.promise;
    await route.continue();
  });
  let polls = 0;
  await second.route(/\/api\/changes(?:\?|$)/, async (route) => {
    if (new URL(second.url()).pathname === "/welcome") {
      polls += 1;
      await over.promise;
    }
    await route.continue();
  });
  const click = link.click();
  await expect(second.getByRole("paragraph").filter({ hasText: "Your login ended." })).toBeVisible();
  await second.waitForTimeout(500);
  ready.resolve(undefined);
  await click;
  await expect(page).toHaveURL(/\/welcome$/);
  over.resolve(undefined);
  await second.waitForTimeout(1_000);
  console.log("TRIAL polls of the other tab at /welcome: " + String(polls));
});
