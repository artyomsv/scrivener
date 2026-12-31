import { expect, test } from "../../fixtures/listeners.ts";
import { askToDelete } from "./documentList.ts";
import { openDocuments, UploadService } from "./documents.ts";

// The answer of a deletion can come between the two presses of a double click (part 08, section 14.6).

test(
  "FR-10 and T-A11-02 the second press of a double click comes after the answer: it stays in the dialog, and the focus goes to the heading of the list",
  { tag: ["@pr", "@FR-10"] },
  async ({ page }) => {
    const service = new UploadService();
    await page.clock.install();
    await service.start(page);
    await openDocuments(page);
    const dialog = await askToDelete(page, "TEST-Brief");
    const button = dialog.getByRole("button", { name: "Delete document" });
    await expect(button).toBeEnabled();
    const row = page.getByRole("row", {
      name: /^TEST-Brief/,
      includeHidden: true,
    });
    await expect(row).toHaveCount(1);
    const box = await button.boundingBox();
    if (box === null) throw new Error("The button is not on the screen");
    // The time of the page stands still, so a slow machine does not make the second press late.
    const now = await page.evaluate(() => Date.now());
    await page.clock.pauseAt(now + 1_000);

    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await page.mouse.up();
    // The answer is there: the row is gone, also behind the dialog.
    await expect
      .poll(async () => {
        await page.clock.runFor(10);
        return row.count();
      })
      .toBe(0);
    await page.clock.runFor(50);
    await page.mouse.down({ clickCount: 2 });
    await page.mouse.up({ clickCount: 2 });

    await page.clock.resume();
    await expect(dialog).toHaveCount(0);
    console.log("MEASURE focus", await page.evaluate(async () => {
      await new Promise((r) => { setTimeout(r, 300); });
      const a = document.activeElement;
      return [a?.localName, a?.id, String(getSelection())].join("|");
    }));
    await expect(
      page.getByRole("heading", { level: 2, name: "2 documents" }),
    ).toBeFocused();
    expect(service.list.removals).toHaveLength(1);
  },
);
