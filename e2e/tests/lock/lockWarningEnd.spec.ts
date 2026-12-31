import path from "node:path";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import {
  KEY_CALLS,
  makeFaults,
  VaultPaths,
} from "../../fixtures/vaultPaths.ts";
import { isTooWide } from "../../fixtures/width.ts";
import { codeField, enterTestCode } from "../unlock/unlock.ts";
import { ID, OpenVault, warning } from "./lock.ts";

// D-LOCK-WARNING before the end of the total time: only a new unlock helps (part 08, section 14.1).

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");
// A trace would hold the program of axe.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06"] };

test(
  "an idle end 10 seconds before the total end cannot move, so only a new unlock is offered",
  TAGS,
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    const vault = new OpenVault();
    vault.endIn(105, 115);
    const end = vault.idleEnd;
    await vault.start(page);
    await page
      .context()
      .route("**/api/vault/checks/*/unlock-key", async (route) => {
        vault.endIn(900);
        await route.fallback();
      });
    await page.goto(`/documents/${ID}`);
    const dialog = warning(page, "Your session ends soon");
    await expect(dialog).toBeVisible();
    await expect(
      dialog.getByRole("button", { name: "Unlock again now", exact: true }),
    ).toBeVisible();
    await expect(dialog.getByRole("button", { name: "Stay open" })).toHaveCount(
      0,
    );
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);

    // A person who still works. The service skips the small gain.
    await page.keyboard.press("Shift");
    await expect.poll(() => vault.activities).toBe(1);
    expect(vault.idleEnd).toBe(end);
    const banner = page.getByRole("banner");
    await expect(banner.getByRole("button", { name: "Stay open" })).toHaveCount(
      0,
    );
    await banner
      .getByRole("button", { name: "Unlock again now", exact: true })
      .click();
    await enterTestCode(codeField(page));
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect(banner).toContainText("Locks in 15 minutes if you do nothing");
    await expect(page).toHaveURL(new RegExp(`/documents/${ID}$`));
    expect(paths.calls).toEqual(KEY_CALLS);
  },
);

for (const { language, title, again, form, field } of [
  {
    language: "en",
    title: "Your session ends soon",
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
      await makeFaults(page);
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
        await tab.goto(`/documents/${ID}`);
        await expect(warning(tab, title)).toBeVisible();
      }
      await page.evaluate(() => {
        Object.assign(window, { testIsSamePage: true });
      });
      // The words have a row of their own in the side bar, so they need not more than two lines.
      const side = await page
        .getByRole("banner")
        .getByRole("button", { name: again, exact: true })
        .boundingBox();
      expect(side?.height).toBeLessThan(60);
      // The reference has no picture for this end. The dialog fades in.
      await page.evaluate(() =>
        Promise.all(document.getAnimations().map(({ finished }) => finished)),
      );
      await takePicture(page, {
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
      if (language === "en") {
        // The component library speaks a busy button in an element of its own for 7 seconds. The first one
        // comes 100 ms late, so it can come after the form. It names a button that is gone by then.
        const spoken = page.getByRole("log").getByRole("img");
        await expect(spoken).toHaveCount(1);
        await expect(spoken).toHaveCount(0, { timeout: 10_000 });
        expect(await axeFaults(page)).toEqual([]);
      }
      await page.setViewportSize({ width: 320, height: 568 });
      expect(await isTooWide(page)).toBe(false);
      await takePicture(page, {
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
        await expect(tab).toHaveURL(new RegExp(`/documents/${ID}$`));
      }
      expect(paths.calls).toEqual([...KEY_CALLS, ...KEY_CALLS]);
      expect(vault.activities).toBe(0);
      expect(
        await page.evaluate(() => Object.hasOwn(window, "testIsSamePage")),
      ).toBe(true);
    },
  );
}

test(
  "at the end of the login, a new unlock gets the same end: the warning says it and offers no other unlock",
  TAGS,
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    const vault = new OpenVault();
    // The login ends then. So each new session has these ends, and the unlock changes nothing.
    vault.endIn(115, 115);
    const end = vault.idleEnd;
    await vault.start(page);
    await page.goto(`/documents/${ID}`);
    await warning(page, "Your session ends soon")
      .getByRole("button", { name: "Unlock again now", exact: true })
      .click();
    await enterTestCode(codeField(page));

    const dialog = warning(page, "Your login ends soon");
    await expect(dialog).toContainText(
      "because your login ends then. A new unlock gives no more time. After that, log in again.",
    );
    expect(paths.calls).toEqual(KEY_CALLS);
    expect(vault.idleEnd).toBe(end);
    // The new step has the first focus again, and it is not on a button.
    await expect(dialog.getByRole("heading")).toBeFocused();
    await expect(codeField(page)).toHaveCount(0);
    await expect(dialog.getByRole("button", { name: /unlock/i })).toHaveCount(
      0,
    );
    await expect(dialog.getByRole("button", { name: /open/i })).toHaveCount(0);
    await expect(
      dialog.getByRole("button", { name: "Lock now", exact: true }),
    ).toBeVisible();
    await page.evaluate(() =>
      Promise.all(document.getAnimations().map(({ finished }) => finished)),
    );
    await takePicture(page, {
      path: `${PICTURES}/lock-warning-login-en.png`,
    });
    // The busy button is spoken in an element of its own, which stays for 7 seconds.
    await expect.poll(() => axeFaults(page), { timeout: 15_000 }).toEqual([]);
    const wide = page.viewportSize();
    await page.setViewportSize({ width: 320, height: 568 });
    expect(await isTooWide(page)).toBe(false);
    // The side bar with the box of the vault needs a wide window.
    await page.setViewportSize(wide ?? { width: 1280, height: 720 });

    await page.keyboard.press("Escape");
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect(page).toHaveURL(new RegExp(`/documents/${ID}$`));
    const banner = page.getByRole("banner");
    await expect(
      banner.getByRole("button", { name: "Lock now", exact: true }),
    ).toBeVisible();
    await expect(banner.getByRole("button", { name: /unlock/i })).toHaveCount(
      0,
    );
  },
);

test(
  "Lock now while the new unlock is on its way stops the call, and the page locks without the code",
  TAGS,
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    const vault = new OpenVault();
    vault.endIn(115, 115);
    await vault.start(page);
    const answer = Promise.withResolvers<undefined>();
    let asked = 0;
    // Asked before the one of VaultPaths. The service works on the key and has not answered yet.
    await page.context().route("**/api/vault/checks/*/unlock-key", async () => {
      asked += 1;
      // The page stops the call, so nothing is left to answer.
      await answer.promise;
    });
    const stopped: string[] = [];
    page.on("requestfailed", (request) => {
      stopped.push(`${request.method()} ${new URL(request.url()).pathname}`);
    });
    await page.goto(`/documents/${ID}`);
    await warning(page, "Your session ends soon")
      .getByRole("button", { name: "Unlock again now", exact: true })
      .click();
    await enterTestCode(codeField(page));
    await expect.poll(() => asked).toBe(1);

    await warning(page, "Unlock again")
      .getByRole("button", { name: "Lock now", exact: true })
      .click();
    await expect(page).toHaveURL(/\/unlock$/);
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    expect(vault.locks).toEqual([{ scope: "THIS" }]);
    await expect
      .poll(() => stopped.filter((name) => name.endsWith("/unlock-key")))
      .toHaveLength(1);

    // The form is gone with its code. The field of the unlock page is a new one.
    await expect(codeField(page)).toHaveValue("");
    expect(asked).toBe(1);
    answer.resolve(undefined);
    await page.unrouteAll({ behavior: "ignoreErrors" });
  },
);
