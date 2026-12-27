import type { Page } from "@playwright/test";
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
  const user = { appState: "SETUP", ...ENDS };
  await page.route("**/api/me", (route) =>
    route.fulfill({ json: { ...user, roles: [], version: "TEST-0.0.1" } }),
  );
  await page.route(/\/api\/changes(?:\?|$)/, (route) =>
    route.fulfill({
      json: { ...user, cursor: "TEST-1", reset: false, items: [] },
    }),
  );
  await page.route(`**${ACTIVITY}`, (route) =>
    route.fulfill({ json: { ...user, roles: [], version: "TEST-0.0.1" } }),
  );
  return paths;
}

/** The person moves the wheel, and the activity call waits for its answer. Returns the refusal. */
async function holdActivityCall(
  page: Page,
  passTime?: () => Promise<void>,
): Promise<() => Promise<void>> {
  let refuse = (): void => undefined;
  let end = (): void => undefined;
  const wait = new Promise<void>((resolve) => {
    refuse = resolve;
  });
  const isOver = new Promise<void>((resolve) => {
    end = resolve;
  });
  await page.route(`**${ACTIVITY}`, async (route) => {
    await wait;
    await route.fulfill({
      status: 423,
      contentType: "application/problem+json",
      body: JSON.stringify({ code: "vault_locked" }),
    });
    end();
  });
  const asked = page.waitForRequest(`**${ACTIVITY}`);
  await page.mouse.wheel(0, 1);
  await passTime?.();
  await asked;
  return () => {
    refuse();
    return isOver;
  };
}

test(
  "a late answer for the old session does not stop the unlock of the set-up",
  TAGS,
  async ({ page }) => {
    const paths = await start(page, "ACTIVE");
    await page.goto("/setup");
    await expect(stepHeading(page, "Continue with your set-up")).toBeVisible();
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
    await press(page, "Make a new code");
    await expect.poll(() => paths.calls).toEqual(["POST /api/vault"]);
    await refuse();
    await expect(
      stepHeading(page, "Save the code that opens your vault"),
    ).toBeFocused();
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

    expectRefusal(page, { path: /^\/api\/vault\/activity$/, status: 423 });
    // The page says at most once in 30 seconds that a person is there.
    const refuse = await holdActivityCall(page, () =>
      page.clock.runFor("00:31"),
    );
    const asksAgain = page.waitForResponse("**/api/me");
    await refuse();
    await asksAgain;
    await expect(page).toHaveURL(/\/setup$/);
    // True or false, because the message of a red "expect" would hold the key.
    expect((await keySheet(page).innerText()) === text).toBe(true);
  },
);
