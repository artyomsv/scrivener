import path from "node:path";
import type { Page } from "@playwright/test";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import {
  compareWithReference,
  showWholePage,
} from "../../fixtures/reference.ts";
import {
  confirmExport,
  FakeExport,
  openExport,
  openParts,
  partButton,
  prepareButton,
} from "./export.ts";

const TAGS = { tag: ["@pr", "@NFR-65"] };
/** So high that nothing scrolls. Otherwise the pane keeps the place where the focus was. */
const DESKTOP = { width: 1280, height: 1500 };
const PHONE = { width: 390, height: 844 };
const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

async function compare(page: Page, state: string, shown = state) {
  const names = await compareWithReference(page, "p26", state, shown);
  expect(names).toContain(`reference-p26-${shown}-desktop-light.png`);
  await wholePicture(page, shown);
}

/** On a desktop the pane scrolls and not the window, so the comparison has only what stands above the fold. */
async function wholePicture(page: Page, name: string): Promise<void> {
  await page.setViewportSize(DESKTOP);
  await takePicture(page, {
    path: path.join(PICTURES, `p26-${name}-1280-en.png`),
    scale: "css",
  });
}

test(
  "T-REF-01 the page of the export before the list, beside the reference",
  TAGS,
  async ({ page }) => {
    const service = new FakeExport();
    await service.start(page);
    await openExport(page);
    await expect(prepareButton(page)).toBeVisible();
    expect(await compareWithReference(page, "p26", "ready")).toEqual([
      "reference-p26-ready-desktop-light.png",
      "reference-p26-ready-desktop-dark.png",
      "reference-p26-ready-phone-light.png",
    ]);
    await wholePicture(page, "ready");
    await prepareButton(page).click();
    await expect(page.getByRole("dialog")).toContainText(
      "You want to export all your documents.",
    );
    expect(
      await compareWithReference(page, "fresh-check", "dialog", "export"),
    ).toContain("reference-fresh-check-export-desktop-light.png");

    const plan = Promise.withResolvers<undefined>();
    service.planWaits = plan.promise;
    service.list = "no";
    await page.setViewportSize(DESKTOP);
    await confirmExport(page);
    const main = page.getByRole("main");
    await expect(main).toContainText("Making the list of parts...");
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await compare(page, "planning");

    expectRefusal(page, { path: /^\/api\/exports$/, status: 500 });
    plan.resolve(undefined);
    await expect(main).toContainText("The export cannot be prepared.");
    await compare(page, "error");

    service.documents = 0;
    await page.reload();
    await expect(main).toContainText("There is nothing to export.");
    await compare(page, "empty");
  },
);

test(
  "T-REF-01 the parts of an export beside the reference",
  TAGS,
  async ({ page }) => {
    await page.setViewportSize(DESKTOP);
    const service = new FakeExport();
    await service.start(page);
    await openParts(page);
    const main = page.getByRole("main");
    await compare(page, "parts");

    await partButton(page, 1).click();
    await expect(main).toContainText("Runs now");
    service.isPartRunning = true;
    await compare(page, "part-running");

    service.isPartRunning = false;
    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page.getByRole("main")).toContainText("A part that runs");
    await compare(page, "locked");

    service.appState = "OPEN";
    await openParts(page);
    service.list = "over";
    expectRefusal(page, { path: /^\/api\/exports\/[^/]+$/, status: 404 });
    await partButton(page, 2).click();
    await expect(main).toContainText("no longer valid");
    await compare(page, "expired");
  },
);

test.describe(() => {
  test.use({ locale: "de-CH" });

  test(
    "the page of the export in German on a phone",
    TAGS,
    async ({ page }) => {
      const service = new FakeExport();
      await service.start(page);
      await page.setViewportSize(PHONE);
      async function picture(name: string): Promise<void> {
        await showWholePage(page);
        await takePicture(page, {
          path: path.join(PICTURES, `p26-${name}-390-de.png`),
          scale: "css",
        });
        await page.setViewportSize(PHONE);
      }
      await openExport(page);
      await expect(prepareButton(page, "de")).toBeVisible();
      await picture("ready");
      await openParts(page, "de");
      await picture("parts");
      await partButton(page, 1, "de").click();
      await expect(page.getByRole("main")).toContainText("Läuft jetzt");
      await picture("part-running");
      service.list = "over";
      service.isPartRunning = false;
      await openExport(page);
      service.list = "no";
      expectRefusal(page, { path: /^\/api\/exports$/, status: 500 });
      await prepareButton(page, "de").click();
      await confirmExport(page, "de");
      await expect(page.getByRole("main")).toContainText(
        "kann nicht vorbereitet werden",
      );
      await picture("error");
    },
  );
});
