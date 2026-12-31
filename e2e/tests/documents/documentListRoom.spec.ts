import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { askToDelete, openRename } from "./documentList.ts";
import { openDocuments, UploadService } from "./documents.ts";

// The list becomes cards, and the layer above it begins to scroll, in the same picture (part 08, sections
// 6.1 and 14). A size that changes again in this picture is one that the browser cannot deliver. Only WebKit
// writes a line about it to the console, so this test asks for the event, which each browser has.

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

const LAYERS = [
  {
    layer: "the form for a name",
    title: "Rename the document",
    open: openRename,
  },
  {
    layer: "the dialog that deletes",
    title: "Delete TEST-Brief?",
    open: askToDelete,
  },
];

for (const { layer, title, open } of LAYERS) {
  test(
    `NFR-65 the list becomes cards behind ${layer} and gives each size only once`,
    { tag: ["@pr", "@NFR-65"] },
    async ({ page }) => {
      await new UploadService().start(page);
      await openDocuments(page);
      await open(page, "TEST-Brief");
      await countUndelivered(page);
      const table = page.getByRole("table", { includeHidden: true });
      const scrolling = page.getByRole("group", { name: title });
      for (let round = 0; round < 3; round += 1) {
        await page.setViewportSize({ width: 320, height: 300 });
        await expect(table).toHaveCount(0);
        await expect(scrolling).toHaveCount(1);
        await page.setViewportSize({ width: 1280, height: 720 });
        await expect(table).toHaveCount(1);
        await expect(scrolling).toHaveCount(0);
      }
      const undelivered = await page.evaluate(
        () => (window as unknown as Counted).undelivered,
      );
      expect(undelivered).toBe(0);
    },
  );
}
