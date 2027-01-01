import { expect, test } from "../../fixtures/listeners.ts";
import { openDocuments, rowsOf, UploadService } from "./documents.ts";
test.use({ trace: "off" });
const TAGS = { tag: ["@pr"] };
test(
  "late: the upload panel works with the keyboard only, and the focus is never lost",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("TEST-2.pdf", "on its way");
    await service.start(page);
    // The file is stored at another moment in each run.
    await page.route("**/api/uploads/*/content", async (route) => {
      await new Promise((go) => setTimeout(go, test.info().repeatEachIndex * 2));
      await route.fallback().catch(() => undefined);
    });
    await openDocuments(page);
    const opener = page.getByRole("button", { name: "Upload documents" });
    await opener.focus();
    await page.keyboard.press("Enter");
    const panel = page.getByRole("complementary");
    await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();

    // The drop area is never the only way: the button opens the choice of the device.
    // First the wait, then the focus. Only after a message of Playwright does the browser give the choice to the
    // test, and Playwright does not wait for the answer. A key goes another way and can come first. The answer to
    // "focus" says that the browser has this message too.
    const waiting = page.waitForEvent("filechooser");
    await panel.getByRole("button", { name: "Choose files" }).focus();
    await page.keyboard.press("Enter");
    await (
      await waiting
    ).setFiles(
      ["TEST-1.pdf", "TEST-2.pdf", "TEST-Leer.pdf"].map((name) => ({
        name,
        mimeType: "",
        buffer: Buffer.from(name.includes("Leer") ? "" : "%PDF-1.4 TEST"),
      })),
    );
    await expect(rowsOf(panel)).toHaveCount(3);

    // The button goes away with its row. The focus stays in the list.
    await panel.getByRole("button", { name: "Remove TEST-Leer.pdf" }).focus();
    await page.keyboard.press("Enter");
    await expect(rowsOf(panel)).toHaveCount(2);
    const list = panel.getByRole("list", { name: "Chosen files" });
    await expect(list).toBeFocused();
    await panel.getByRole("button", { name: "Cancel TEST-2.pdf" }).focus();
    await page.keyboard.press("Space");
    await expect(rowsOf(panel)).toHaveCount(1);
    await expect(list).toBeFocused();

    // Tab does not leave the panel.
    for (let press = 0; press < 12; press += 1) {
      await page.keyboard.press("Tab");
      const isInside = await panel.evaluate((element) =>
        element.contains(document.activeElement),
      );
      expect(isInside).toBe(true);
    }
    // Escape closes it, and the focus goes back to the button that opened it. The file stays.
    await page.keyboard.press("Escape");
    await expect(panel).toHaveCount(0);
    await expect(opener).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(rowsOf(panel)).toHaveCount(1);
  },
);
