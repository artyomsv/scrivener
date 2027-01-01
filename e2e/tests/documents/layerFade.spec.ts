import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { ID, openDocument, OpenVault } from "../lock/lock.ts";
import { openDocuments, openPanel, UploadService } from "./documents.ts";

// A panel and a dialog fade in. Escape in this time must not wait for the end of the fade: a browser can leave it
// standing (seen in WebKit on a busy machine). Here the fade takes one minute.

const TAGS = { tag: ["@pr", "@FR-20"] };

async function slowDown(page: Page): Promise<void> {
  await page.evaluate(() => {
    document.documentElement.style.setProperty("--motion-base", "60s");
  });
}

/** The fade has started and is not over. */
async function expectFade(page: Page): Promise<void> {
  await expect
    .poll(() =>
      page.evaluate(() =>
        document
          .getAnimations()
          .some(
            (each) =>
              each instanceof CSSTransition &&
              each.transitionProperty === "opacity" &&
              each.playState === "running",
          ),
      ),
    )
    .toBe(true);
}

test(
  "Escape closes the upload panel while it still fades in",
  TAGS,
  async ({ page }) => {
    await new UploadService().start(page);
    await openDocuments(page);
    await slowDown(page);
    const panel = await openPanel(page);
    await expectFade(page);
    await page.keyboard.press("Escape");
    await expect(panel).toHaveCount(0);
    await expect(
      page.getByRole("button", { name: "Upload documents" }).first(),
    ).toBeFocused();
  },
);

test(
  "Escape closes a dialog while it still fades in",
  TAGS,
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await openDocument(page);
    await slowDown(page);
    // The chip with the menu is for a small window.
    await page.setViewportSize({ width: 390, height: 844 });
    await page.getByRole("button", { name: "Vault: Open" }).click();
    await page.getByRole("menuitem", { name: "Lock everywhere" }).click();
    const dialog = page.getByRole("dialog", { name: "Lock everywhere?" });
    await expect(dialog).toBeAttached();
    await expectFade(page);
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(page).toHaveURL(new RegExp(`/documents/${ID}$`));
    expect(vault.locks).toEqual([]);
  },
);
