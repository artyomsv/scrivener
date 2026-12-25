import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { target } from "../../target.ts";
import {
  breakLoginService,
  openWithReason,
  REASONS,
  SENTENCE,
} from "./welcome.ts";

// P01 with the real service. Nobody is logged in.

const TAGS = { tag: ["@pr", "@FR-01", "@NFR-65"] };
const DOWN = "The login service does not answer.";

/** The text of the part of the page that the keyboard is on. */
function focused(page: Page): Promise<string> {
  return page.evaluate(() => document.activeElement?.textContent ?? "");
}

function line(page: Page, text: string | RegExp) {
  return page.getByRole("paragraph").filter({ hasText: text });
}

function version(page: Page) {
  return line(page, /^Version \S+$/);
}

function kept(page: Page): Promise<string> {
  return page.evaluate(() =>
    JSON.stringify([
      document.documentElement.outerHTML,
      document.title,
      history.state,
      Object.entries(localStorage),
      Object.entries(sessionStorage),
    ]),
  );
}

test("the keyboard comes to the login first", TAGS, async ({ page }) => {
  await page.goto("/welcome");
  await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
  await page.keyboard.press("Tab");
  // The shell brings this link. It is the only one that may come before the login.
  if ((await focused(page)) === "Skip to content") {
    await page.keyboard.press("Tab");
  }
  for (const name of [
    "Log in",
    "English",
    "Deutsch",
    "Light",
    "Dark",
    "System",
    "Privacy",
  ]) {
    expect(await focused(page)).toBe(name);
    await page.keyboard.press("Tab");
  }
});

test("the login opens before the service answers", TAGS, async ({ page }) => {
  // These calls never get an answer.
  await page.route(/\/api\/(me|public-config)$/, () => undefined);
  await page.goto("/welcome");
  const asked = page.waitForRequest(
    (request) => new URL(request.url()).pathname === "/api/auth/login",
  );
  await page.getByRole("link", { name: "Log in" }).click();
  const request = await asked;
  expect(request.isNavigationRequest()).toBe(true);
  expect(request.method()).toBe("GET");
  expect(new URL(request.url()).search).toBe("");
  await page.waitForURL(
    (url) => url.origin === new URL(target.loginUrl).origin,
  );
  await page.unrouteAll({ behavior: "ignoreErrors" });
});

for (const [reason, message] of Object.entries(REASONS)) {
  test(`the message is shown once: ${reason}`, TAGS, async ({ page }) => {
    await openWithReason(page, reason);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      SENTENCE.en,
    );
    await expect(line(page, message)).toBeVisible();
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
    expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
    expect(new URL(page.url()).href).toMatch(/\/welcome$/);
    await page.reload();
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
    await expect(line(page, message)).toHaveCount(0);
  });
}

test("an unknown reason shows nothing", TAGS, async ({ page }) => {
  await openWithReason(page, "CANARY-reason");
  // The version comes with the last answer.
  await expect(version(page)).toBeVisible();
  expect(await kept(page)).not.toContain("CANARY");
});

test("no text of the address is on the page", TAGS, async ({ page }) => {
  const calls: string[] = [];
  page.on("request", (request) => {
    if (!request.isNavigationRequest()) calls.push(request.url());
  });
  await page.goto("/welcome?reason=LOGGED_OUT&error=CANARY-query#CANARY-part");
  await expect(version(page)).toBeVisible();
  await expect(page).toHaveTitle(/^Welcome - \S+$/);
  for (const message of [...Object.values(REASONS), DOWN]) {
    await expect(line(page, message)).toHaveCount(0);
  }
  expect(await kept(page)).not.toContain("CANARY");
  expect(calls.join("\n")).not.toContain("CANARY");
});

test(
  "the login service is down, and then it is back",
  TAGS,
  async ({ page }) => {
    const repair = await breakLoginService(page);
    await page.goto("/welcome");
    const again = page.getByRole("button", { name: "Try again" });
    await expect(again).toBeVisible();
    // The second one is in the live region.
    await expect(line(page, DOWN).first()).toHaveText(
      `${DOWN} Your documents are not affected.`,
    );
    await expect(page.getByRole("link", { name: "Log in" })).toHaveCount(0);
    await repair();
    await again.click();
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
    await expect(page.getByRole("heading", { level: 1 })).toBeFocused();
    await expect(again).toHaveCount(0);
  },
);

test(
  "language and theme change at once and stay",
  { tag: ["@pr", "@NFR-64", "@NFR-65"] },
  async ({ page }) => {
    await page.goto("/welcome");
    const heading = page.getByRole("heading", { level: 1 });
    await page.getByRole("button", { name: "Deutsch" }).click();
    await expect(heading).toHaveText(SENTENCE.de);
    await page.getByRole("button", { name: "Dunkel" }).click();
    const look = () =>
      page.evaluate(() => [
        document.documentElement.lang,
        getComputedStyle(document.documentElement).colorScheme,
      ]);
    expect(await look()).toEqual(["de", "dark"]);
    await page.reload();
    await expect(heading).toHaveText(SENTENCE.de);
    expect(await look()).toEqual(["de", "dark"]);
    await expect(
      page.getByRole("button", { name: "Dunkel", pressed: true }),
    ).toBeVisible();
  },
);
