import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { deleteDialog, idOf, upload } from "./documentList.ts";
import {
  chooseFiles,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
} from "./documents.ts";

// The button of D-DELETE takes no press that was meant for something else (part 08, section 14.6): the
// second tap of a double tap, and a press on "Cancel" that comes together with the answer of the read.

const TAGS = { tag: ["@pr", "@FR-10"] };

interface Box {
  x: number;
  y: number;
  width: number;
  height: number;
}

async function boxOf(button: Locator): Promise<Box> {
  const box = await button.boundingBox();
  if (box === null) throw new Error("The button is not on the screen");
  return box;
}

function middleOf({ x, y, width, height }: Box): [number, number] {
  return [x + width / 2, y + height / 2];
}

/** The time of the page stands still from here on. So a slow machine does not make the second tap late. */
async function stopTime(page: Page): Promise<void> {
  await page.clock.pauseAt(Date.now() + 1_000);
}

/** One stored file in the open upload panel. Gives its button "Delete". */
async function storedFile(page: Page): Promise<Locator> {
  const panel = await openPanel(page);
  await chooseFiles(page, panel, [pdf("TEST-Brief.pdf")]);
  await expect(rowsOf(panel)).toContainText([
    /Stored\. Not read yet|Gespeichert/,
  ]);
  return rowsOf(panel).getByRole("button", { name: /^Delete | löschen$/ });
}

/** Opens the line "In work" with one file that failed. Gives its button "Delete". */
async function failedFile(page: Page): Promise<Locator> {
  await page
    .getByRole("group")
    .filter({ hasText: /^In work/ })
    .click();
  return page
    .getByRole("list", { name: "Files in work" })
    .getByRole("button", { name: "Delete TEST-Brief.pdf" });
}

/** Opens the menu of a document. Gives its entry "Delete". */
async function menuEntry(page: Page): Promise<Locator> {
  await page.getByRole("button", { name: "Actions for TEST-Brief" }).tap();
  return page.getByRole("menuitem", { name: "Delete" });
}

test.describe(() => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 844 } });

  for (const { place, open, title, words } of [
    {
      place: "in the upload panel",
      open: storedFile,
      title: "Delete TEST-Brief.pdf?",
      words: "Delete file",
    },
    {
      place: "in the line In work",
      open: failedFile,
      title: "Delete TEST-Brief.pdf?",
      words: "Delete file",
    },
    {
      place: "in the menu of a document",
      open: menuEntry,
      title: "Delete TEST-Brief?",
      words: "Delete document",
    },
  ]) {
    test(
      `FR-10 a double tap on Delete ${place} of a phone deletes nothing`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        service.list.work = [upload(1, "TEST-Brief.pdf", "FAILED")];
        await page.clock.install();
        await service.start(page);
        await openDocuments(page);
        const opener = await open(page);
        const first = middleOf(await boxOf(opener));
        await stopTime(page);
        await page.touchscreen.tap(...first);
        await page.clock.runFor(100);
        const dialog = await deleteDialog(page, title);
        await expect(dialog.getByRole("paragraph")).toContainText([
          "Backups keep locked copies for max 35 days.",
        ]);
        const button = dialog.getByRole("button", { name: words });
        const second = middleOf(await boxOf(button));
        // At the place of the first tap, and on the button that deletes, wherever it stands.
        await page.touchscreen.tap(...first);
        await page.touchscreen.tap(...second);
        await page.clock.runFor(400);
        await expect(button).toBeDisabled();
        await page.touchscreen.tap(...second);
        await page.clock.runFor(400);
        await expect(button).toBeEnabled();
        await expect(dialog).toBeVisible();
        expect(service.list.removals).toEqual([]);

        // The same place counts now, so the taps before did reach the button.
        await page.clock.resume();
        await page.touchscreen.tap(...second);
        await expect(dialog).toHaveCount(0);
        expect(service.list.removals).toHaveLength(1);
      },
    );
  }
});

test(
  "FR-10 a press that began before the button was on deletes nothing when it ends",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.work = [upload(1, "TEST-Brief.pdf", "FAILED")];
    await page.clock.install();
    await service.start(page);
    await openDocuments(page);
    const opener = await failedFile(page);
    await stopTime(page);
    await opener.click();
    await page.clock.runFor(100);
    const dialog = await deleteDialog(page, "Delete TEST-Brief.pdf?");
    const button = dialog.getByRole("button", { name: "Delete file" });
    await page.mouse.move(...middleOf(await boxOf(button)));
    await expect(button).toBeDisabled();
    await page.mouse.down();
    await page.clock.runFor(800);
    await expect(button).toBeEnabled();
    await page.mouse.up();
    await page.clock.runFor(200);
    await expect(dialog).toBeVisible();
    expect(service.list.removals).toEqual([]);
    await page.clock.resume();
    await button.click();
    await expect(dialog).toHaveCount(0);
    expect(service.list.removals).toHaveLength(1);
  },
);

/** True if both have a point in common. */
function overlap(one: Box, other: Box): boolean {
  return (
    one.x < other.x + other.width &&
    other.x < one.x + one.width &&
    one.y < other.y + other.height &&
    other.y < one.y + one.height
  );
}

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });

    test(
      `FR-10 the button that deletes never comes to the place where Cancel was while the dialog read: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        await service.start(page);
        await openDocuments(page);
        const opener = await storedFile(page);
        for (const [width, height] of [
          [1280, 900],
          [390, 844],
          [320, 568],
        ] as const) {
          await page.setViewportSize({ width, height });
          for (const count of [0, 2]) {
            service.madeOf = [idOf(1), idOf(2)].slice(0, count);
            const answer = Promise.withResolvers<undefined>();
            service.readWaits = answer.promise;
            await opener.click();
            const dialog = await deleteDialog(
              page,
              language === "en"
                ? "Delete TEST-Brief.pdf?"
                : "TEST-Brief.pdf löschen?",
            );
            const [red, cancel] = [
              dialog.getByRole("button", { name: /^(Delete|Datei) / }),
              dialog.getByRole("button", { name: /^(Cancel|Abbrechen)$/ }),
            ];
            await expect(dialog.getByRole("status")).toBeVisible();
            await expect(red).toBeDisabled();
            const before = await boxOf(cancel);
            answer.resolve(undefined);
            await expect(dialog.getByRole("status")).toHaveCount(0);
            const after = await boxOf(red);
            expect(
              overlap(before, after),
              `${String(width)} px, ${String(count)} documents: Cancel was at ${JSON.stringify(before)}, and the red button is at ${JSON.stringify(after)}`,
            ).toBe(false);
            await cancel.click();
            await expect(dialog).toHaveCount(0);
          }
        }
        expect(service.list.removals).toEqual([]);
      },
    );
  });
}
