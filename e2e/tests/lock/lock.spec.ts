import path from "node:path";
import { pageFaults } from "../../fixtures/accessibility.ts";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { expectNowhere, ID, openDocument, OpenVault } from "./lock.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

/** Among the other pictures in the report of the run. */
const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");
const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06", "@NFR-67"] };
const IN_TIME = { timeout: 1_000 };
const NOT_LOCKED = "This page is empty, but the server did not answer.";

test(
  "T-UIX-03 Lock now opens the unlock page in both tabs before the server answers",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    const { promise, resolve } = Promise.withResolvers<undefined>();
    vault.answer = promise;
    await vault.start(page);
    const second = await page.context().newPage();
    await openDocument(second);
    await page.goto("/activity");
    // Firefox writes an error line for a font whose download stops, because the tab leaves the page.
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "Activity",
    );
    await page.evaluate(() => document.fonts.ready.then(() => null));
    await openDocument(page);
    await page.getByRole("button", { name: "Lock now" }).first().click();
    await Promise.all(
      [page, second].map((tab) => expect(tab).toHaveURL(/\/unlock$/, IN_TIME)),
    );
    expect(vault.locks).toEqual([{ scope: "THIS" }]);
    resolve(undefined);
    for (const tab of [page, second]) {
      await expect(tab.getByLabel("Vault code", { exact: true })).toBeVisible();
      // The page that was open comes back after the unlock. Nothing else is stored.
      expect(await tab.evaluate(() => Object.entries(sessionStorage))).toEqual([
        ["docvault.return", `/documents/${ID}`],
      ]);
    }
    await expect(page.getByRole("main")).toContainText("You locked");
    // The locked page took the place of the open one, so "Back" cannot show it.
    await page.goBack();
    await expect(page).toHaveURL(/\/activity$/);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "Activity",
    );
  },
);

test(
  "a lock call that failed: the page stays empty, says it and tries again",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    vault.isLost = true;
    await vault.start(page);
    await openDocument(page);
    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page).toHaveURL(/\/unlock$/, IN_TIME);
    const main = page.getByRole("main");
    await expect(main).toContainText(NOT_LOCKED);
    await expect(main).toContainText(
      /The vault can stay open until \d\d:\d\d\./,
    );
    // The page comes a moment after its frame, and it brings its title.
    await expect(page.getByLabel("Vault code", { exact: true })).toBeVisible();
    await expect(main).not.toContainText("You locked your vault.");
    await expect(main).toContainText("Not sure if locked");
    await expect(page.getByRole("banner")).toContainText("Not sure if locked");
    await expectNowhere(page, "Vault locked");
    expect(await pageFaults(page, "P03")).toEqual([]);
    // With a fixed time the pictures of two runs are equal. Only the text changes, so React keeps its nodes.
    await main.evaluate((element) => {
      const texts = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
      while (texts.nextNode()) {
        const { currentNode: text } = texts;
        text.nodeValue = (text.nodeValue ?? "").replace(/\d\d:\d\d/, "00:00");
      }
    });
    // The reference has no state for it, so it stands beside the normal state.
    expect(
      await compareWithReference(page, "p03", "ready", "lock-failed"),
    ).toHaveLength(3);
    vault.isLost = false;
    await page.getByRole("button", { name: "Try again" }).click();
    await expect(main).not.toContainText(NOT_LOCKED);
    await expect(main).toContainText("You locked your vault.");
    await expect(page.getByRole("banner")).toContainText("Vault locked");
    await expectNowhere(page, "Not sure");
    expect(vault.locks).toEqual([{ scope: "THIS" }, { scope: "THIS" }]);
  },
);

test(
  "an error of the lock call: no tab says that the vault is locked, until a new try locks",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    expectRefusal(page, { path: /^\/api\/vault\/lock$/, status: 500 });
    vault.isBroken = true;
    await vault.start(page);
    const second = await page.context().newPage();
    await openDocument(second);
    await openDocument(page);
    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page.getByRole("main")).toContainText(
      "This page is empty, but the server answered with an error.",
    );
    for (const tab of [page, second]) {
      await expect(tab.getByRole("banner")).toContainText("Not sure if locked");
      await expect(tab.getByRole("main")).toContainText("Not sure if locked");
      await expectNowhere(tab, "Vault locked");
    }
    vault.isBroken = false;
    await page.getByRole("button", { name: "Try again" }).click();
    for (const tab of [page, second]) {
      await expect(tab.getByRole("banner")).toContainText("Vault locked");
      await expectNowhere(tab, "Not sure");
    }
    // Only the first tab has called.
    expect(vault.locks).toHaveLength(2);
  },
);

test(
  "the tab that locks is closed before the answer: the other tab is empty and not sure",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    const { promise, resolve } = Promise.withResolvers<undefined>();
    vault.answer = promise;
    await vault.start(page);
    const caller = await page.context().newPage();
    await openDocument(page);
    await openDocument(caller);
    await caller.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page).toHaveURL(/\/unlock$/);
    await expect.poll(() => vault.locks).toHaveLength(1);
    // An answer of the service after the end of the lock call is the true word too. It waits until the
    // test has looked: once in about 40 runs the page already said "Vault locked" here.
    const { promise: later, resolve: answerQuestions } =
      Promise.withResolvers<undefined>();
    vault.questions = later;
    await caller.close();
    resolve(undefined);
    const banner = page.getByRole("banner");
    await expect(banner).toContainText("Not sure if locked");
    await expectNowhere(page, "Vault locked");
    answerQuestions(undefined);
    // Nobody sends the second message now, so the next question brings the true word.
    await page.reload();
    await expect(banner).toContainText("Vault locked");
    await expectNowhere(page, "Not sure");
  },
);

test(
  "a movement of the mouse sends no activity call, and a key sends one",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await openDocument(page);
    await page.mouse.move(100, 100);
    await page.mouse.move(300, 300, { steps: 5 });
    await expect.poll(() => vault.polls.length).toBeGreaterThan(0);
    expect(vault.activities).toBe(0);
    await page.keyboard.press("Shift");
    await expect.poll(() => vault.activities).toBe(1);
    // No poll counts as an action of the user.
    expect(vault.polls.filter((header) => header !== undefined)).toEqual([]);
  },
);

test(
  "T-UIX-03 the page empties itself at its end time, although no answer says that the vault is locked",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    vault.endIn(10);
    await vault.start(page);
    await openDocument(page);
    // No poll helps here: each one still says that the vault is open.
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 20_000 });
    await expect(page.getByRole("banner")).toContainText("Not sure if locked");
    await expect(page.getByRole("main")).toContainText(
      "Locked after 15 minutes without activity.",
    );
    expect(vault.locks).toEqual([]);
  },
);

test(
  "T-UIX-03 a vault that ended elsewhere empties the page at the next poll",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await openDocument(page);
    await expect.poll(() => vault.polls.length).toBeGreaterThan(0);
    vault.end();
    // The pause between two polls is 15 seconds.
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 20_000 });
    await expect(page.getByRole("banner")).toContainText("Vault locked");
  },
);

test(
  "T-REF-01 the other tab in German, also on a small phone, says that it is not sure",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    expectRefusal(page, { path: /^\/api\/vault\/lock$/, status: 500 });
    vault.isBroken = true;
    await vault.start(page);
    await page.addInitScript(() => {
      localStorage.setItem("docvault.lang", "de");
    });
    const caller = await page.context().newPage();
    await openDocument(caller);
    await page.goto(`/documents/${ID}`);
    await caller.getByRole("button", { name: "Lock now" }).first().click();
    const banner = page.getByRole("banner");
    await expect(banner).toContainText("Unklar, ob gesperrt");
    // The page comes a moment after its frame, and it brings its title.
    await expect(page.getByLabel("Tresorcode", { exact: true })).toBeVisible();
    await takePicture(page, { path: `${PICTURES}/not-sure-de-desktop.png` });
    await page.setViewportSize({ width: 320, height: 700 });
    expect(await pageFaults(page, "P03")).toEqual([]);
    await takePicture(page, { path: `${PICTURES}/not-sure-de-320.png` });
    vault.isBroken = false;
    await page.getByRole("button", { name: "Erneut versuchen" }).click();
    await expect(page.getByRole("main")).not.toContainText("Unklar");
  },
);

test("T-REF-01 Lock everywhere asks once", TAGS, async ({ page }) => {
  const vault = new OpenVault();
  await vault.start(page);
  await openDocument(page);
  const dialog = page.getByRole("dialog", { name: "Lock everywhere?" });
  async function ask(): Promise<void> {
    await page.getByRole("button", { name: "Vault: Open" }).click();
    await page.getByRole("menuitem", { name: "Lock everywhere" }).click();
    await expect(dialog).toBeVisible();
  }
  // The chip with the menu is for a small window.
  await page.setViewportSize({ width: 390, height: 844 });
  await ask();
  expect(
    await compareWithReference(page, "lock-everywhere", "dialog"),
  ).not.toEqual([]);
  expect(await axeFaults(page)).toEqual([]);
  await dialog.getByRole("button", { name: "Cancel" }).click();
  await expect(dialog).toHaveCount(0);
  expect(vault.locks).toEqual([]);

  await page.setViewportSize({ width: 390, height: 844 });
  await ask();
  await dialog.getByRole("button", { name: "Lock everywhere" }).click();
  await expect(page).toHaveURL(/\/unlock$/, IN_TIME);
  await expect(dialog).toHaveCount(0);
  expect(vault.locks).toEqual([{ scope: "ALL" }]);
});
