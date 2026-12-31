import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { expectConflict, openRename, askToDelete } from "./documentList.ts";
import { openDocuments, openPanel, UploadService } from "./documents.ts";

// Trial only. Says what is measured, and is never red for a size.
function watch(page: Page) {
  return page.evaluate(() => {
    const w = window as unknown as { seen: string[] };
    w.seen = [];
    window.addEventListener("error", (e) => { w.seen.push(e.message); });
  });
}
function look(page: Page) {
  return page.evaluate(() => ({
    size: `${innerWidth}x${innerHeight}`,
    scrolls: [...document.querySelectorAll("section [role=group][aria-labelledby]")].length,
    table: document.querySelectorAll("main table").length,
    seen: (window as unknown as { seen: string[] }).seen,
  }));
}
for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH", trace: "off" });
    for (const layer of ["rename", "upload", "delete", "none", "privacy"] as const) {
      test(`measure ${layer} ${language}`, async ({ page }) => {
        const service = new UploadService();
        await service.start(page);
        await openDocuments(page);
        if (layer === "rename") {
          const panel = await openRename(page, "TEST-Brief");
          await panel.getByRole("textbox", { name: /^Name/ }).fill("TEST-Brief vom Amt");
          service.list.renameElsewhere(1, "TEST-Brief der Bank");
          expectConflict(page);
          await panel.getByRole("button", { name: /^(Save|Speichern)$/ }).click();
          await expect(panel).toContainText("TEST-Brief der Bank");
        }
        if (layer === "upload") await openPanel(page);
        if (layer === "delete") await askToDelete(page, "TEST-Brief", language === "en" ? "Delete TEST-Brief?" : "TEST-Brief löschen?");
        if (layer === "privacy") await page.goto("/privacy");
        await watch(page);
        const all = [await look(page)];
        for (const size of [{ width: 320, height: 568 }, { width: 1280, height: 720 }, { width: 320, height: 300 }]) {
          await page.setViewportSize(size);
          await page.evaluate(async () => { for (let i = 0; i < 4; i += 1) await new Promise((r) => { requestAnimationFrame(r); }); });
          all.push(await look(page));
        }
        console.log(`MEASURE ${test.info().project.name} ${layer} ${language} ${JSON.stringify(all)}`);
      });
    }
  });
}
