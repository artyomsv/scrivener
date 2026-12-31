import type { BrowserContext, Locator, Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { VaultPaths } from "../../fixtures/vaultPaths.ts";
import { openRename } from "../documents/documentList.ts";
import { openDocuments, UploadService } from "../documents/documents.ts";
import { codeField, enterTestCode } from "../unlock/unlock.ts";
import { comeBack, expectNowhere, OpenVault, warning } from "./lock.ts";

// The time between a new unlock and the answer of GET /api/me (part 08, section 4). The old end passes in it.

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06"] };
const NAME = "TEST-Brief";
/** The page waits so long for the ends of the new session. */
const LONGEST_WAIT = 5_000;

interface Unlocked {
  field: Locator;
  oldEnd: number;
  /** When the service had said "yes" at the latest. */
  openedAt: number;
  /** GET /api/me and the polls answer only after it. */
  answer: () => void;
}

/** A name is typed, and 2 seconds before the old end the service makes a new session. */
async function unlockLate(page: Page): Promise<Unlocked> {
  const paths = new VaultPaths();
  paths.save("ACTIVE");
  await paths.start(page);
  const service = new UploadService();
  await service.start(page);
  const vault = new OpenVault();
  vault.facts = { loginMark: service.loginMark };
  await vault.start(page);
  await openDocuments(page);
  const panel = await openRename(page, NAME);
  const field = panel.getByRole("textbox", { name: /^Name/ });
  await field.fill("CANARY-typed");
  await expect.poll(() => vault.activities).toBeGreaterThan(0);

  vault.locksAtEnd = true;
  vault.endIn(11, 11);
  const oldEnd = Date.parse(vault.idleEnd ?? "");
  await comeBack(page);
  const hold = Promise.withResolvers<undefined>();
  await page
    .context()
    .route("**/api/vault/checks/*/unlock-key", async (route) => {
      await expect
        .poll(() => Date.now(), { timeout: 20_000, intervals: [100] })
        .toBeGreaterThan(oldEnd - 2_000);
      vault.questions = hold.promise;
      vault.endIn(900);
      await route.fallback();
    });
  await warning(page, "Your session ends soon")
    .getByRole("button", { name: "Unlock again now", exact: true })
    .click();
  const opened = page.waitForResponse("**/api/vault/checks/*/unlock-key", {
    timeout: 25_000,
  });
  await enterTestCode(codeField(page));
  await opened;
  const openedAt = Date.now();
  expect(openedAt).toBeLessThan(oldEnd);
  return {
    field,
    oldEnd,
    openedAt,
    answer: () => {
      hold.resolve(undefined);
    },
  };
}

async function waitUntil(time: number): Promise<void> {
  await expect
    .poll(() => Date.now(), { timeout: 10_000, intervals: [50] })
    .toBeGreaterThan(time);
}

async function expectLocked(page: Page, timeout: number): Promise<void> {
  await expect(page).toHaveURL(/\/unlock$/, { timeout });
  await expect(page.getByRole("textbox", { name: /^Name/ })).toHaveCount(0);
  await expectNowhere(page, NAME);
}

/** The calls that wait have no page any more. */
async function end(context: BrowserContext, answer: () => void): Promise<void> {
  answer();
  await context.unrouteAll({ behavior: "ignoreErrors" });
}

test(
  "the page and its input stay when the old end passes before the answer of /api/me",
  TAGS,
  async ({ page }) => {
    test.setTimeout(60_000);
    const { field, oldEnd, answer } = await unlockLate(page);
    await waitUntil(oldEnd + 1_000);
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect(field).toHaveValue("CANARY-typed");
    await expect(page).toHaveURL(/\/documents$/);

    answer();
    await expect(page.getByRole("banner")).toContainText(
      "Locks in 15 minutes if you do nothing",
    );
    await waitUntil(oldEnd + LONGEST_WAIT + 1_000);
    await expect(field).toHaveValue("CANARY-typed");
    await expect(page).toHaveURL(/\/documents$/);
  },
);

test(
  "the page locks 5 seconds after the new unlock when /api/me never answers",
  TAGS,
  async ({ page, context }) => {
    test.setTimeout(60_000);
    const { field, oldEnd, openedAt, answer } = await unlockLate(page);
    await waitUntil(oldEnd + 500);
    await expect(field).toHaveValue("CANARY-typed");
    // The page looks once in a second, and this test needs some time too.
    await expectLocked(page, openedAt + LONGEST_WAIT + 2_000 - Date.now());
    await end(context, answer);
  },
);

test(
  "a lock from another tab empties the page at once, also between a new unlock and the answer of /api/me",
  TAGS,
  async ({ page, context }) => {
    test.setTimeout(60_000);
    const { field, openedAt, oldEnd, answer } = await unlockLate(page);
    await waitUntil(oldEnd);
    await expect(field).toHaveValue("CANARY-typed");
    // The message that "Lock now" of another tab sends.
    await page.evaluate(() => {
      const otherTab = new BroadcastChannel("docvault");
      otherTab.postMessage({ type: "locked" });
      otherTab.close();
    });
    await expect(field).toHaveCount(0, { timeout: 1_000 });
    expect(Date.now()).toBeLessThan(openedAt + LONGEST_WAIT);
    // The service still says that the vault is open. The lock wins.
    answer();
    await expectLocked(page, 5_000);
    await waitUntil(openedAt + LONGEST_WAIT + 1_000);
    await expect(page).toHaveURL(/\/unlock$/);
    await end(context, answer);
  },
);
