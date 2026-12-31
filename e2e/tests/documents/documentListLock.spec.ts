import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { expectNowhere } from "../lock/lock.ts";
import {
  askToDelete,
  documentRows,
  openRename,
  paper,
} from "./documentList.ts";
import {
  chooseFiles,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
} from "./documents.ts";

// A lock and another login while the list of P05 is open (part 08, section 4). It has its own file,
// because a test of the lock never repeats.

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06", "@NFR-67"] };

/** What a browser can keep of a page outside of its memory. */
function keptBy(page: Page): Promise<string> {
  return page.evaluate(() =>
    JSON.stringify([
      Object.entries(localStorage),
      Object.entries(sessionStorage),
      document.cookie,
      history.state,
      window.name,
      document.title,
      window.location.href,
    ]),
  );
}

test(
  "T-UIX-03 a lock takes the list and the open form for a name away, and the unlock brings the list back",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [paper(1, "CANARY-name")];
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toContainText(["CANARY-name"]);
    const panel = await openRename(page, "CANARY-name");
    await panel.getByRole("textbox", { name: /^Name/ }).fill("CANARY-typed");

    // The open form covers the page, so the person locks in a second tab.
    const second = await page.context().newPage();
    await openDocuments(second);
    await second.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 1_000 });
    await expect(page.getByRole("complementary")).toHaveCount(0);
    for (const tab of [page, second]) {
      await expectNowhere(tab, "CANARY");
      expect(await keptBy(tab)).not.toContain("CANARY");
    }
    // The locked page asks for no document.
    const asked = service.list.queries.length;

    service.appState = "OPEN";
    await second.goto("/privacy");
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "opened" });
    });
    await expect(page).toHaveURL(/\/documents$/);
    await expect(documentRows(page)).toContainText(["CANARY-name"]);
    expect(service.list.queries.length).toBeGreaterThan(asked);
    // The typed name was content of the open vault. It is gone, and nothing was sent.
    await expectNowhere(page, "CANARY-typed");
    expect(service.list.changes).toEqual([]);
  },
);

test(
  "T-REF-01 and NFR-67 the locked documents page says only how many files wait to be sent",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("CANARY-file.pdf", "on its way");
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [pdf("CANARY-file.pdf")]);
    await expect(rowsOf(panel)).toContainText([/Sending, \d+%/]);

    const second = await page.context().newPage();
    await openDocuments(second);
    await second.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page).toHaveURL(/\/unlock$/);
    await expect(page.getByRole("main")).toContainText(
      "1 file waits to be sent. It goes on after the unlock.",
    );
    await expectNowhere(page, "CANARY");
    // The other tab has no file that waits, so it says nothing about files.
    await expect(second.getByRole("main")).not.toContainText("to be sent");
    expect(await compareWithReference(page, "p05", "locked")).toEqual([
      "reference-p05-locked-desktop-light.png",
    ]);
  },
);

test(
  "after another login in another tab the list of the person before is nowhere",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [paper(1, "CANARY-of-a")];
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toContainText(["CANARY-of-a"]);

    // Another person logs in and unlocks in a second tab. All tabs have one login, and this tab never
    // heard of a lock.
    service.loginMark = "TEST-mark-b";
    service.list.documents = [paper(2, "TEST-of-b")];
    const second = await page.context().newPage();
    await second.goto("/privacy");
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "opened" });
    });
    await expect(documentRows(page)).toHaveText([/TEST-of-b/]);
    await expectNowhere(page, "CANARY");
    expect(await keptBy(page)).not.toContain("CANARY");
    // The old list went away with the element that had the focus. Now it is on the new list.
    await expect(
      page.getByRole("heading", { level: 2, name: "1 document" }),
    ).toBeFocused();
  },
);

test(
  "after another login in another tab the open form for a name of the person before is gone",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [paper(1, "CANARY-of-a")];
    await service.start(page);
    await openDocuments(page);
    const panel = await openRename(page, "CANARY-of-a");
    await panel.getByRole("textbox", { name: /^Name/ }).fill("CANARY-typed");

    // Another person logs in and unlocks in a second tab. This tab stays on its page.
    service.loginMark = "TEST-mark-b";
    service.list.documents = [paper(2, "TEST-of-b")];
    const second = await page.context().newPage();
    await second.goto("/privacy");
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "opened" });
    });
    // An open form hides the table from a screen reader.
    await expect(
      page.getByRole("table", { includeHidden: true }),
    ).toContainText("TEST-of-b");

    // The chosen row was content of the person before. No form comes back with its name, its ID and its
    // version. The text of a field is not in the text of the page, so the fields are read too.
    await expect(page.getByRole("complementary")).toHaveCount(0);
    for (const field of await page.getByRole("textbox").all()) {
      expect(await field.inputValue()).not.toContain("CANARY");
    }
    await expectNowhere(page, "CANARY");
    expect(await keptBy(page)).not.toContain("CANARY");
    expect(service.list.changes).toEqual([]);
    // Without the form, the page is there for a screen reader again, and the focus is on the new list.
    await expect(page.getByRole("table")).toContainText("TEST-of-b");
    await expect(
      page.getByRole("heading", { level: 2, name: "1 document" }),
    ).toBeFocused();
  },
);

test(
  "T-UIX-03 a lock closes the dialog that deletes and takes the name away, and nothing is sent",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [paper(1, "CANARY-name")];
    await service.start(page);
    await openDocuments(page);
    await askToDelete(page, "CANARY-name");

    // The dialog covers the page, so the person locks in a second tab.
    const second = await page.context().newPage();
    await openDocuments(second);
    await second.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 1_000 });
    await expect(page.getByRole("dialog")).toHaveCount(0);
    for (const tab of [page, second]) {
      await expectNowhere(tab, "CANARY");
      expect(await keptBy(tab)).not.toContain("CANARY");
    }

    service.appState = "OPEN";
    await second.goto("/privacy");
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "opened" });
    });
    await expect(page).toHaveURL(/\/documents$/);
    await expect(documentRows(page)).toContainText(["CANARY-name"]);
    // The question was one of the open vault. It does not come back, and nothing was deleted.
    await expect(page.getByRole("dialog")).toHaveCount(0);
    expect(service.list.removals).toEqual([]);
  },
);

test(
  "NFR-67 a lock between the answer of a deletion and the end of its dialog: no line on the locked page names the document",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [paper(1, "CANARY-name")];
    await page.clock.install();
    await service.start(page);
    await openDocuments(page);
    const second = await page.context().newPage();
    await second.goto("/privacy");
    const dialog = await askToDelete(page, "CANARY-name");
    const button = dialog.getByRole("button", { name: "Delete document" });
    await expect(button).toBeEnabled();
    const box = await button.boundingBox();
    if (box === null) throw new Error("The button is not on the screen");
    // The time of the page stands still, so the dialog cannot close before the lock.
    const now = await page.evaluate(() => Date.now());
    await page.clock.pauseAt(now + 1_000);
    await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2);
    await expect
      .poll(async () => {
        await page.clock.runFor(10);
        return page
          .getByRole("row", { name: /^CANARY-name/, includeHidden: true })
          .count();
      })
      .toBe(0);
    expect(service.list.removals).toHaveLength(1);
    await expect(dialog).toHaveCount(1);

    service.appState = "LOCKED";
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "locked" });
    });
    await expect(page).toHaveURL(/\/unlock$/);
    await expect(dialog).toHaveCount(0);
    await page.clock.runFor(1_000);
    await expectNowhere(page, "CANARY");
    expect(await keptBy(page)).not.toContain("CANARY");
    await page.clock.resume();
  },
);

test(
  "after another login in another tab the dialog that deletes a document of the person before is gone",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [paper(1, "CANARY-of-a")];
    await service.start(page);
    await openDocuments(page);
    await askToDelete(page, "CANARY-of-a");

    // Another person logs in and unlocks in a second tab. This tab stays on its page.
    service.loginMark = "TEST-mark-b";
    service.list.documents = [paper(1, "TEST-of-b")];
    const second = await page.context().newPage();
    await second.goto("/privacy");
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "opened" });
    });
    await expect(page.getByRole("table")).toContainText("TEST-of-b");
    // The document of the new person has the same ID here. No dialog names it, and no press can delete it.
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expectNowhere(page, "CANARY");
    expect(await keptBy(page)).not.toContain("CANARY");
    expect(service.list.removals).toEqual([]);
    await expect(
      page.getByRole("heading", { level: 2, name: "1 document" }),
    ).toBeFocused();
  },
);
