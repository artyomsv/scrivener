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
  const now = await page.evaluate(() => Date.now());
  await page.clock.pauseAt(now + 1_000);
}

/** One stored file in the open upload panel. */
async function storeFile(page: Page): Promise<void> {
  const panel = await openPanel(page);
  await chooseFiles(page, panel, [pdf("TEST-Brief.pdf")]);
  await expect(rowsOf(panel)).toContainText([
    /Stored\. Not read yet|Gespeichert/,
  ]);
}

function deleteStored(page: Page): Locator {
  return rowsOf(page.getByRole("complementary")).getByRole("button", {
    name: /^Delete | löschen$/,
  });
}

async function openWork(page: Page): Promise<void> {
  await page
    .getByRole("group")
    .filter({ hasText: /^In work/ })
    .click();
}

function deleteInWork(page: Page): Locator {
  return page
    .getByRole("list", { name: "Files in work" })
    .getByRole("button", { name: "Delete TEST-Brief.pdf" });
}

async function deleteInMenu(page: Page): Promise<Locator> {
  await page.getByRole("button", { name: "Actions for TEST-Brief" }).tap();
  return page.getByRole("menuitem", { name: "Delete" });
}

const OPENERS = [
  {
    place: "in the upload panel",
    prepare: storeFile,
    find: deleteStored,
    title: "Delete TEST-Brief.pdf?",
    words: "Delete file",
  },
  {
    place: "in the line In work",
    prepare: openWork,
    find: deleteInWork,
    title: "Delete TEST-Brief.pdf?",
    words: "Delete file",
  },
  {
    place: "in the menu of a document",
    prepare: () => Promise.resolve(),
    find: deleteInMenu,
    title: "Delete TEST-Brief?",
    words: "Delete document",
  },
];

test.describe(() => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 844 } });

  for (const { place, prepare, find, title, words } of OPENERS) {
    test(
      `FR-10 a double tap on Delete ${place} of a phone deletes nothing`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        service.list.work = [upload(1, "TEST-Brief.pdf", "FAILED")];
        await page.clock.install();
        await service.start(page);
        await openDocuments(page);
        await prepare(page);

        /** The first tap opens the dialog, and 100 ms later the finger comes down again. */
        async function tapOnce(): Promise<[number, number]> {
          const at = middleOf(await boxOf(await find(page)));
          await stopTime(page);
          await page.touchscreen.tap(...at);
          await page.clock.runFor(100);
          await deleteDialog(page, title);
          return at;
        }
        const dialog = page.getByRole("dialog");

        await test.step("the second tap comes to the same place", async () => {
          const at = await tapOnce();
          await page.touchscreen.tap(...at);
          await page.clock.runFor(1_000);
          expect(service.list.removals).toEqual([]);
          await page.clock.resume();
          // It can have been on "Cancel", the safe way out. Then Escape would go to the panel below.
          if (await dialog.isVisible()) await page.keyboard.press("Escape");
          await expect(dialog).toHaveCount(0);
        });

        await test.step("the second tap comes on the button that deletes", async () => {
          await tapOnce();
          await expect(dialog.getByRole("paragraph")).toContainText([
            "Backups keep locked copies for max 35 days, or longer when the backup job stops.",
          ]);
          const button = dialog.getByRole("button", { name: words });
          const at = middleOf(await boxOf(button));
          await page.touchscreen.tap(...at);
          await page.clock.runFor(400);
          await expect(button).toBeDisabled();
          await page.touchscreen.tap(...at);
          await page.clock.runFor(400);
          await expect(button).toBeEnabled();
          await expect(dialog).toBeVisible();
          expect(service.list.removals).toEqual([]);

          // The same place counts now, so the taps before did reach the button.
          await page.clock.resume();
          await page.touchscreen.tap(...at);
          await expect(dialog).toHaveCount(0);
          expect(service.list.removals).toHaveLength(1);
        });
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
    await openWork(page);
    const opener = deleteInWork(page);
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
        await storeFile(page);
        const opener = deleteStored(page);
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
