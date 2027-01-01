import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { expectConflict, openRename } from "./documentList.ts";
import { openDocuments, UploadService } from "./documents.ts";

// A side panel in a window that gets smaller, as on a phone that somebody turns (part 08, section 6.1). It
// begins to scroll and gets a new height. When both happen inside one message about a size, the browser cannot
// deliver the second one. Only WebKit writes this to the console, so this test asks for the event, which
// Chromium has too.

interface Counted {
  undelivered?: number;
}

function countUndelivered(page: Page): Promise<void> {
  return page.evaluate(() => {
    const counted = window as unknown as Counted;
    counted.undelivered = 0;
    window.addEventListener("error", ({ message }) => {
      if (message.includes("ResizeObserver")) {
        counted.undelivered = (counted.undelivered ?? 0) + 1;
      }
    });
  });
}

// The long German text scrolls in the small window as soon as the panel is narrow, and before it is lower.
test.use({ locale: "de-CH" });

test(
  "NFR-65 a side panel that begins to scroll in a smaller window gives each size only once",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const panel = await openRename(page, "TEST-Brief");
    await panel.getByRole("textbox", { name: /^Name/ }).fill("TEST-Neu");
    service.list.renameElsewhere(1, "TEST-Brief der Bank");
    expectConflict(page);
    await panel.getByRole("button", { name: "Speichern" }).click();
    await expect(panel).toContainText("TEST-Brief der Bank");

    await countUndelivered(page);
    const scrolling = panel.getByRole("group", { name: "Dokument umbenennen" });
    for (let round = 0; round < 3; round += 1) {
      await page.setViewportSize({ width: 320, height: 568 });
      await expect(scrolling).toHaveCount(1);
      await page.setViewportSize({ width: 1280, height: 720 });
      await expect(scrolling).toHaveCount(0);
    }
    const undelivered = await page.evaluate(
      () => (window as unknown as Counted).undelivered,
    );
    expect(undelivered).toBe(0);
  },
);
