import type { Page } from "@playwright/test";
import { holdActivityCall } from "../../fixtures/lateActivity.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { VaultPaths } from "../../fixtures/vaultPaths.ts";
import { KEY_CALLS, openVault } from "../setup/setup.ts";
import { ID, openDocument, OpenVault } from "./lock.ts";

// The answer "locked" for the activity call comes late. The page asks how the vault is now.

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06", "@NFR-67"] };
const REFUSAL = { path: /^\/api\/vault\/activity$/, status: 423 };

/** Opens a document in two tabs. */
async function openTwoTabs(page: Page): Promise<Page> {
  const second = await page.context().newPage();
  await openDocument(second);
  await openDocument(page);
  return second;
}

async function expectOpen(tab: Page): Promise<void> {
  await expect(tab).toHaveURL(new RegExp(`/documents/${ID}$`));
  await expect(
    tab.getByRole("heading", { level: 1, name: "Document" }),
  ).toBeVisible();
}

test(
  "a late refusal of the activity call leaves both tabs open while the vault is open",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    const second = await openTwoTabs(page);
    const refuse = await holdActivityCall(second);
    expectRefusal(page, REFUSAL);
    const asksAgain = second.waitForResponse("**/api/me");
    await refuse();
    await asksAgain;
    await expectOpen(second);
    await expectOpen(page);
  },
);

test(
  "T-UIX-03 a true refusal of the activity call empties both tabs within 1 second",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    const second = await openTwoTabs(page);
    const refuse = await holdActivityCall(second);
    vault.end();
    expectRefusal(page, REFUSAL);
    await refuse();
    await Promise.all(
      [page, second].map((tab) =>
        expect(tab).toHaveURL(/\/unlock$/, { timeout: 1_000 }),
      ),
    );
  },
);

test(
  "on the unlock page, a late refusal of a second tab does not stop the unlock",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    paths.lock();
    await paths.start(page, true);
    const second = await openTwoTabs(page);
    const refuse = await holdActivityCall(second);
    await page.getByRole("button", { name: "Lock now" }).first().click();
    for (const tab of [page, second]) {
      await expect(tab).toHaveURL(/\/unlock$/);
    }
    const answer = paths.hold();
    await openVault(page);
    await expect.poll(() => paths.calls).toEqual(KEY_CALLS);
    await refuse();
    vault.open();
    answer();
    await expectOpen(page);
    await expectOpen(second);
  },
);
