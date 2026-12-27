import type { Page } from "@playwright/test";
import { holdActivityCall } from "../../fixtures/lateActivity.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import {
  hasFacts,
  KEY_CALLS,
  keySheet,
  openVault,
  press,
  stepHeading,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

// The page says that a person is there, and the same person presses a button that ends the vault session. The
// answer for the old session comes late here, each time.

const ACTIVITY = "/api/vault/activity";
const REFUSAL = { path: /^\/api\/vault\/activity$/, status: 423 };
const CONTINUE = "Continue with your set-up";
const KEY_FOR = "Your recovery key opens the vault if the code is lost";
const TAGS = { tag: ["@pr", "@FR-06", "@FR-11"] };
/** The page knows a session of the vault only by its end. */
const ENDS = {
  idleEndsAt: "1970-01-01T00:15:00Z",
  totalEndsAt: "1970-01-01T08:00:00Z",
};

async function start(
  page: Page,
  state: "ENROLLED" | "ACTIVE",
): Promise<VaultPaths> {
  const paths = new VaultPaths();
  paths.save(state);
  await paths.start(page);
  await turnOnSetup(page);
  await useTestCode(page);
  const context = page.context();
  const user = { appState: "SETUP", ...ENDS };
  await context.route("**/api/me", (route) =>
    route.fulfill({ json: { ...user, roles: [], version: "TEST-0.0.1" } }),
  );
  await context.route(/\/api\/changes(?:\?|$)/, (route) =>
    route.fulfill({
      json: { ...user, cursor: "TEST-1", reset: false, items: [] },
    }),
  );
  await context.route(`**${ACTIVITY}`, (route) =>
    route.fulfill({ json: { ...user, roles: [], version: "TEST-0.0.1" } }),
  );
  return paths;
}

test(
  "a late answer for the old session does not stop the unlock of the set-up",
  TAGS,
  async ({ page }) => {
    const paths = await start(page, "ACTIVE");
    await page.goto("/setup");
    await expect(stepHeading(page, CONTINUE)).toBeVisible();
    const refuse = await holdActivityCall(page);
    const answer = paths.hold();
    await openVault(page);
    await expect.poll(() => paths.calls).toEqual(KEY_CALLS);
    await refuse();
    answer();
    await expect(stepHeading(page, KEY_FOR)).toBeFocused();
    await expect(page).toHaveURL(/\/setup$/);
  },
);

test(
  "a late answer for the old session does not reach the page after a new start",
  TAGS,
  async ({ page }) => {
    const paths = await start(page, "ENROLLED");
    await page.goto("/setup");
    await expect(
      stepHeading(page, "Enter the code that you saved"),
    ).toBeVisible();
    const refuse = await holdActivityCall(page);
    let answer = (): void => undefined;
    const wait = new Promise<void>((resolve) => {
      answer = resolve;
    });
    await page.route("**/api/vault", async (route) => {
      if (route.request().method() === "POST") await wait;
      await route.fallback();
    });
    const asked = page.waitForRequest(
      (request) =>
        request.method() === "POST" && request.url().endsWith("/api/vault"),
    );
    await press(page, "Make a new code");
    await asked;
    await refuse();
    answer();
    await expect(
      stepHeading(page, "Save the code that opens your vault"),
    ).toBeFocused();
    expect(paths.calls).toEqual(["POST /api/vault"]);
  },
);

test(
  "the refusal of a second tab does not stop the unlock of the first one",
  TAGS,
  async ({ page }) => {
    const paths = await start(page, "ACTIVE");
    await page.goto("/setup");
    const second = await page.context().newPage();
    await second.goto("/setup");
    for (const tab of [page, second]) {
      await expect(stepHeading(tab, CONTINUE)).toBeVisible();
    }
    const refuse = await holdActivityCall(second);
    const answer = paths.hold();
    await openVault(page);
    await expect.poll(() => paths.calls).toEqual(KEY_CALLS);
    expectRefusal(page, REFUSAL);
    const asksAgain = second.waitForResponse("**/api/me");
    await refuse();
    await asksAgain;
    answer();
    await expect(stepHeading(page, KEY_FOR)).toBeFocused();
    await expect(stepHeading(second, CONTINUE)).toBeVisible();
  },
);

test(
  "a recovery key that is shown stays on the page when the vault session ends",
  TAGS,
  async ({ page }) => {
    await page.clock.install();
    await start(page, "ACTIVE");
    await page.goto("/setup");
    await openVault(page);
    await press(page, "Show my recovery key");
    await expect(stepHeading(page, "Print this key now")).toBeFocused();
    expect(await hasFacts(page, "Key no. 1, ")).toBe(true);
    const text = await keySheet(page).innerText();

    expectRefusal(page, REFUSAL);
    // The page says at most once in 30 seconds that a person is there.
    const refuse = await holdActivityCall(page, () =>
      page.clock.runFor("00:31"),
    );
    let questions = 0;
    await page.route("**/api/me", (route) => {
      questions += 1;
      // Without an end time, the session is over.
      return route.fulfill({
        json: { appState: "SETUP", roles: [], version: "TEST-0.0.1" },
      });
    });
    await refuse();
    // The second question comes after the page has dropped the data of the vault.
    await expect.poll(() => questions).toBeGreaterThan(1);
    await expect(page).toHaveURL(/\/setup$/);
    // True or false, because the message of a red "expect" would hold the key.
    expect((await keySheet(page).innerText()) === text).toBe(true);
  },
);
