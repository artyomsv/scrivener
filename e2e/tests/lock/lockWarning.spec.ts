import path from "node:path";
import type { Locator, Page } from "@playwright/test";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { KEY_CALLS, VaultPaths } from "../../fixtures/vaultPaths.ts";
import { codeField, enterTestCode } from "../unlock/unlock.ts";
import { openDocument, OpenVault } from "./lock.ts";

// D-LOCK-WARNING (part 08, section 14.1). The clock is the real one: the service gives an end that is near.

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");
const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06"] };
const IDLE = "Your vault locks soon";
const TOTAL = "Your session ends soon";
/** Two polls: the first one can have started before the change. */
const NEXT_POLL = { timeout: 35_000 };

function warning(page: Page, name = IDLE): Locator {
  return page.getByRole("alertdialog", { name });
}

async function openWith(
  page: Page,
  idleSeconds: number,
  totalSeconds?: number,
): Promise<OpenVault> {
  const vault = new OpenVault();
  vault.endIn(idleSeconds, totalSeconds);
  await vault.start(page);
  await openDocument(page);
  return vault;
}

/** Words that the window cuts, or a page that scrolls to the side. */
function isTooWide(page: Page): Promise<boolean> {
  return page.evaluate(
    () =>
      document.documentElement.scrollWidth >
      document.documentElement.clientWidth,
  );
}

test(
  "T-A11-06 T-REF-01 the warning is read aloud, and one key makes the time longer",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 115);
    const dialog = warning(page);
    await expect(dialog).toContainText(
      /It locks at \d\d:\d\d, in 2 minutes, because nothing was done\./,
    );
    await expect(dialog.getByRole("heading")).toBeFocused();
    // A screen reader reads these words when the dialog opens.
    await expect(dialog).toHaveAccessibleDescription(/^It locks at /);
    expect(
      await compareWithReference(page, "lock-warning", "dialog"),
    ).toHaveLength(2);
    expect(await axeFaults(page)).toEqual([]);
    await page.setViewportSize({ width: 320, height: 568 });
    expect(await isTooWide(page)).toBe(false);
    await page.screenshot({ path: `${PICTURES}/lock-warning-320.png` });

    // The two keys are no activity by themselves: only the button calls the service.
    await page.keyboard.press("Tab");
    const stay = dialog.getByRole("button", { name: "Stay open" });
    await expect(stay).toBeFocused();
    expect(vault.activities).toBe(0);
    await page.keyboard.press("Enter");
    await expect(dialog).toHaveCount(0);
    expect(vault.activities).toBe(1);
  },
);

test(
  "T-A11-06 Escape changes no time, and at 1 minute the warning comes again",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 75);
    const dialog = warning(page);
    await expect(dialog).toContainText("in 2 minutes");
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(dialog).toContainText("in 1 minute,", { timeout: 15_000 });
    expect(vault.activities).toBe(0);
    vault.isActivityBroken = true;
    await dialog.getByRole("button", { name: "Stay open" }).click();
    await expect(dialog).toContainText("The server did not answer.");
    await expect(page.getByRole("alert")).toContainText(
      "The server did not answer.",
    );
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    // The next key is a normal action again.
    vault.isActivityBroken = false;
    await page.keyboard.press("Shift");
    await expect.poll(() => vault.activities).toBe(2);
    await expect(page.getByRole("banner")).toContainText(/Locks in 15 minutes/);
  },
);

test(
  "a key in another tab makes the time longer and closes the warning here",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 115);
    const other = await page.context().newPage();
    await openDocument(other);
    for (const tab of [page, other]) await expect(warning(tab)).toBeVisible();
    await other.keyboard.press("Escape");
    await expect(warning(other)).toHaveCount(0);
    await expect(warning(page)).toBeVisible();
    expect(vault.activities).toBe(0);
    await other.keyboard.press("Shift");
    await expect.poll(() => vault.activities).toBe(1);
    await expect(warning(page)).toHaveCount(0, NEXT_POLL);
  },
);

test(
  "without an action the page locks at the end, also below the warning",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 12);
    await expect(warning(page)).toBeVisible();
    await page.keyboard.press("a");
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 20_000 });
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    expect(vault.activities).toBe(0);
  },
);

for (const { language, title, again, form, field } of [
  {
    language: "en",
    title: TOTAL,
    again: "Unlock again now",
    form: "Unlock again",
    field: "Vault code",
  },
  {
    language: "de",
    title: "Ihre Sitzung endet bald",
    again: "Jetzt noch einmal entsperren",
    form: "Noch einmal entsperren",
    field: "Tresorcode",
  },
]) {
  test(
    `at the total end, a new unlock keeps the page in both tabs: ${language}`,
    TAGS,
    async ({ page }) => {
      const paths = new VaultPaths();
      paths.save("ACTIVE");
      await paths.start(page);
      const vault = new OpenVault();
      vault.endIn(115, 115);
      await vault.start(page);
      let isRefused = false;
      // Asked before the one of VaultPaths, and that one gives the answer.
      await page
        .context()
        .route("**/api/vault/checks/*/unlock-key", async (route) => {
          if (!isRefused) vault.endIn(900);
          isRefused = false;
          await route.fallback();
        });
      const other = await page.context().newPage();
      for (const tab of [other, page]) {
        // Not for the whole browser: axe opens an empty page, and that one has no storage.
        await tab.addInitScript((lang) => {
          localStorage.setItem("docvault.lang", lang);
        }, language);
        await tab.goto("/documents");
        await expect(warning(tab, title)).toBeVisible();
      }
      await page.evaluate(() => {
        Object.assign(window, { testIsSamePage: true });
      });
      // The reference has no picture for this end.
      await page.screenshot({
        path: `${PICTURES}/lock-warning-total-${language}.png`,
      });
      expect(await axeFaults(page)).toEqual([]);
      await expect(
        warning(page, title).getByRole("button", { name: /open|offen/i }),
      ).toHaveCount(0);

      await warning(page, title)
        .getByRole("button", { name: again, exact: true })
        .click();
      const dialog = warning(page, form);
      const code = codeField(page, field);
      await expect(code).toBeVisible();
      await expect(dialog.getByRole("heading")).toBeFocused();
      // The component library speaks a busy button in an element of its own for 7 seconds.
      await expect(page.getByRole("log").getByRole("img")).toHaveCount(0, {
        timeout: 10_000,
      });
      expect(await axeFaults(page)).toEqual([]);
      await page.setViewportSize({ width: 320, height: 568 });
      expect(await isTooWide(page)).toBe(false);
      await page.screenshot({
        path: `${PICTURES}/lock-warning-form-${language}-320.png`,
      });

      isRefused = true;
      paths.refuseOnce({ code: "unlock_failed", status: 422 });
      await enterTestCode(code);
      await expect(code).toBeFocused();
      await expect(code).toHaveValue("");
      await expect(dialog).toBeVisible();

      await enterTestCode(code);
      for (const tab of [page, other]) {
        await expect(tab.getByRole("alertdialog")).toHaveCount(0);
        await expect(tab).toHaveURL(/\/documents$/);
      }
      expect(paths.calls).toEqual([...KEY_CALLS, ...KEY_CALLS]);
      expect(vault.activities).toBe(0);
      expect(
        await page.evaluate(() => Object.hasOwn(window, "testIsSamePage")),
      ).toBe(true);
    },
  );
}
