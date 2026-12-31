import path from "node:path";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { VaultPaths } from "../../fixtures/vaultPaths.ts";
import { isTooWide } from "../../fixtures/width.ts";
import { codeField, enterTestCode } from "../unlock/unlock.ts";
import { ID, OpenVault, warning } from "./lock.ts";

// D-LOCK-WARNING at the end of the login: no unlock gives more time (part 08, section 14.1). Each tab knows it
// from GET /api/me.

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");
// A trace would hold the program of axe.
test.use({ trace: "off" });

for (const { language, title, start, words, unlock, stay, lock } of [
  {
    language: "en",
    title: "Your login ends soon",
    start: "Your vault locks at ",
    words:
      "because your login ends then. A new unlock gives no more time. After that, log in again.",
    unlock: /unlock/i,
    stay: /open/i,
    lock: "Lock now",
  },
  {
    language: "de",
    title: "Ihre Anmeldung endet bald",
    start: "Ihr Tresor wird um ",
    words:
      "weil dann Ihre Anmeldung endet. Ein neues Entsperren bringt keine Zeit mehr. Melden Sie sich danach neu an.",
    unlock: /entsperren/i,
    stay: /offen/i,
    lock: "Jetzt sperren",
  },
]) {
  test(
    `at the end of the login the first warning says it in each tab and after a new load: ${language}`,
    { tag: ["@pr", "@no-repeat", "@FR-06"] },
    async ({ page }) => {
      const vault = new OpenVault();
      vault.endIn(115, 115);
      vault.facts = { loginEndsAt: vault.idleEnd ?? "" };
      await vault.start(page);
      const other = await page.context().newPage();
      for (const tab of [other, page]) {
        await tab.addInitScript((lang) => {
          localStorage.setItem("docvault.lang", lang);
        }, language);
        await tab.goto(`/documents/${ID}`);
        await expect(warning(tab, title)).toContainText(start);
        await expect(warning(tab, title)).toContainText(words);
      }
      await page.reload();
      const dialog = warning(page, title);
      await expect(dialog).toContainText(words);
      // Never on a button: the next key of a person who types would press it.
      await expect(dialog.getByRole("heading")).toBeFocused();
      for (const name of [unlock, stay]) {
        await expect(dialog.getByRole("button", { name })).toHaveCount(0);
      }
      await expect(
        dialog.getByRole("button", { name: lock, exact: true }),
      ).toBeVisible();
      await page.evaluate(() =>
        Promise.all(document.getAnimations().map(({ finished }) => finished)),
      );
      await takePicture(page, {
        path: `${PICTURES}/lock-warning-login-${language}.png`,
      });
      expect(await axeFaults(page)).toEqual([]);
      const wide = page.viewportSize();
      await page.setViewportSize({ width: 320, height: 568 });
      expect(await isTooWide(page)).toBe(false);
      await takePicture(page, {
        path: `${PICTURES}/lock-warning-login-${language}-320.png`,
      });
      // The side bar with the box of the vault needs a wide window.
      await page.setViewportSize(wide ?? { width: 1280, height: 720 });

      await page.keyboard.press("Escape");
      await expect(page.getByRole("alertdialog")).toHaveCount(0);
      const banner = page.getByRole("banner");
      await expect(
        banner.getByRole("button", { name: lock, exact: true }),
      ).toBeVisible();
      await expect(banner.getByRole("button", { name: unlock })).toHaveCount(0);
    },
  );
}

test(
  "a new unlock that ends with the login: the form is gone, and the focus is on the heading of the warning",
  { tag: ["@pr", "@no-repeat", "@FR-06"] },
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    const vault = new OpenVault();
    vault.endIn(115, 115);
    await vault.start(page);
    await page
      .context()
      .route("**/api/vault/checks/*/unlock-key", async (route) => {
        // The service of the release before did not tell this end.
        vault.facts = { loginEndsAt: vault.idleEnd ?? "" };
        await route.fallback();
      });
    await page.goto(`/documents/${ID}`);
    await warning(page, "Your session ends soon")
      .getByRole("button", { name: "Unlock again now", exact: true })
      .click();
    await enterTestCode(codeField(page));
    const dialog = warning(page, "Your login ends soon");
    await expect(dialog).toBeVisible();
    await expect(codeField(page)).toHaveCount(0);
    // The field had the focus. The next key must not meet a button.
    await expect(dialog.getByRole("heading")).toBeFocused();
  },
);
