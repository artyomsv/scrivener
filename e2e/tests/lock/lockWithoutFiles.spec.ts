import path from "node:path";
import type { Page } from "@playwright/test";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { isTooWide } from "../../fixtures/width.ts";
import { ID, openDocument, OpenVault, warning } from "./lock.ts";

// The shell of a logged-in person comes in a file of its own (part 08, section 2.4). It is there before the
// first page, so the lock and its warning need no file when the network is away. Without it there is no page.

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");
// A trace would hold the program of axe.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06"] };

const ALL_FILES = /\/assets\//;
const SHELL = /\/assets\/shellParts-[^/]*\.js$/;
const TEXTS = /\/assets\/(?:de|en)-[^/]*\.js$/;
const MISSING = "A new version is available.";

/** From now on, these files do not come. The browser writes a line for each one that it asks for. */
async function breakFiles(page: Page, files: RegExp): Promise<void> {
  for (let line = 0; line < 30; line += 1) {
    expectRefusal(page, { path: files, status: 404 });
  }
  await page.context().route(files, (route) => route.fulfill({ status: 404 }));
}

/** No file comes any more, and no answer of the service reaches the page. */
async function takeNetworkAway(page: Page, vault: OpenVault): Promise<void> {
  await breakFiles(page, ALL_FILES);
  vault.isAway = true;
  vault.isLost = true;
  vault.isActivityBroken = true;
}

/** The content is gone, and no word says that the server has locked. */
async function expectEmpty(page: Page): Promise<void> {
  await expect(
    page.getByRole("heading", { level: 1, name: "Document" }),
  ).toHaveCount(0);
  await expect(page.getByRole("banner")).toContainText("Not sure if locked");
}

test(
  "without the network, Lock now empties this tab and the other one, and each says how to go on",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    const second = await page.context().newPage();
    await openDocument(second);
    await openDocument(page);
    await takeNetworkAway(page, vault);
    await page.getByRole("button", { name: "Lock now" }).first().click();
    for (const tab of [page, second]) {
      await expect(tab).toHaveURL(/\/unlock$/, { timeout: 1_000 });
      await expectEmpty(tab);
      // The unlock page is a later file, and it did not come.
      await expect(tab.getByRole("heading", { level: 1 })).toHaveText(MISSING);
      await expect(
        tab.getByRole("button", { name: "Load again" }),
      ).toBeVisible();
    }
    expect(vault.locks).toEqual([{ scope: "THIS" }]);
  },
);

test(
  "without the network, the page still empties itself at its end time",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    vault.endIn(12);
    await vault.start(page);
    await openDocument(page);
    await takeNetworkAway(page, vault);
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 20_000 });
    await expectEmpty(page);
    expect(vault.locks).toEqual([]);
  },
);

test(
  "without the network, the warning still opens, and its Lock now works",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    vault.endIn(135);
    await vault.start(page);
    await openDocument(page);
    await takeNetworkAway(page, vault);
    const dialog = warning(page);
    await expect(dialog).toHaveCount(0);
    await expect(dialog).toBeVisible({ timeout: 25_000 });
    await dialog.getByRole("button", { name: "Stay open" }).click();
    await expect(dialog).toContainText("The server did not answer.");
    await dialog.getByRole("button", { name: "Lock now" }).click();
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 1_000 });
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expectEmpty(page);
  },
);

test(
  "a late shell: no page before it, and nothing jumps when it comes",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await page.addInitScript(() => {
      Object.assign(window, { testShift: 0 });
      // Only Chromium measures it. Firefox writes a warning when a page asks for it.
      if (!PerformanceObserver.supportedEntryTypes.includes("layout-shift"))
        return;
      new PerformanceObserver((list) => {
        for (const entry of list.getEntries()) {
          const shift = window as unknown as { testShift: number };
          shift.testShift += (entry as unknown as { value: number }).value;
        }
      }).observe({ type: "layout-shift", buffered: true });
    });
    const held = Promise.withResolvers<undefined>();
    await page.route(SHELL, async (route) => {
      await held.promise;
      await route.continue();
    });
    const known = page.waitForResponse("**/api/me");
    await page.goto(`/documents/${ID}`, { waitUntil: "commit" });
    await known;
    await expect(
      page.getByRole("heading", { name: "The page is loading." }),
    ).toBeVisible();
    // Not one that goes away during a press.
    await expect(page.getByRole("button")).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "Document" })).toHaveCount(
      0,
    );
    held.resolve(undefined);
    await expect(
      page.getByRole("heading", { level: 1, name: "Document" }),
    ).toBeVisible();
    await expect(
      page.getByRole("button", { name: "Lock now" }).first(),
    ).toBeVisible();
    // Part 08, section 20 (CLS).
    const shift = await page.evaluate(
      () => (window as unknown as { testShift: number }).testShift,
    );
    expect(shift).toBeLessThan(0.1);
  },
);

test(
  "a missing shell: no page, a message, Lock now and a way to load it again",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await breakFiles(page, SHELL);
    await page.goto(`/documents/${ID}`);
    const heading = page.getByRole("heading", { level: 1 });
    await expect(heading).toHaveText(MISSING);
    await expect(heading).toBeFocused();
    await expect(page).toHaveTitle(/^A new version is available\. - /);
    expect(await axeFaults(page)).toEqual([]);
    await takePicture(page, { path: `${PICTURES}/missing-shell-en.png` });
    await page.setViewportSize({ width: 320, height: 568 });
    expect(await isTooWide(page)).toBe(false);

    const lock = page.getByRole("button", { name: "Lock now", exact: true });
    vault.isLost = true;
    await lock.click();
    await expect(page.getByRole("main")).toContainText(
      "Not sure if your vault is locked.",
    );
    vault.isLost = false;
    await lock.click();
    await expect(page).toHaveURL(/\/unlock$/);
    expect(vault.locks).toEqual([{ scope: "THIS" }, { scope: "THIS" }]);

    await expect(heading).toHaveText(MISSING);
    await page.context().unroute(SHELL);
    await page.getByRole("button", { name: "Load again" }).click();
    await expect(page.getByLabel("Vault code", { exact: true })).toBeVisible();
    await expect(page.getByRole("banner")).toContainText("Vault locked");
  },
);

test(
  "the first page asks who the user is before its texts are there",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    const held = Promise.withResolvers<undefined>();
    await page.route(TEXTS, async (route) => {
      await held.promise;
      await route.continue();
    });
    const known = page.waitForResponse("**/api/me");
    await page.goto(`/documents/${ID}`, { waitUntil: "commit" });
    await known;
    await expect(page.getByRole("heading")).toHaveCount(0);
    held.resolve(undefined);
    await expect(
      page.getByRole("heading", { level: 1, name: "Document" }),
    ).toBeVisible();
  },
);

test(
  "the pages for everybody ask for no shell",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const asked: string[] = [];
    page.on("request", (request) => {
      asked.push(new URL(request.url()).pathname);
    });
    for (const address of ["/welcome", "/privacy", "/documents/TEST-name"]) {
      await page.goto(address);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    }
    expect(asked.some((file) => file.includes("/assets/"))).toBe(true);
    expect(asked.filter((file) => file.includes("/shellParts-"))).toEqual([]);
  },
);

test(
  "an old browser gets its screen, and asks for no user and no shell",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await page.addInitScript(() => {
      Reflect.deleteProperty(window, "BroadcastChannel");
    });
    const asked: string[] = [];
    page.on("request", (request) => {
      asked.push(new URL(request.url()).pathname);
    });
    await page.goto(`/documents/${ID}`);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "This browser cannot open your vault.",
    );
    expect(asked.some((file) => file.includes("/assets/"))).toBe(true);
    expect(asked.filter((file) => /^\/api\/|\/shellParts-/.test(file))).toEqual(
      [],
    );
  },
);
