import { expect, test } from "../../fixtures/listeners.ts";
import { expectNowhere } from "../lock/lock.ts";
import {
  chooseFiles,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
} from "./documents.ts";

// A lock while the upload panel sends a file (part 08, page P05 and section 4). It has its own file,
// because a test of the lock never repeats.

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-20", "@NFR-67"] };
const NAME = "CANARY-name.pdf";

test(
  "NFR-67 a lock takes the open upload panel away, and after the unlock the file goes on by itself",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set(NAME, "on its way");
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [pdf(NAME)]);
    await expect(rowsOf(panel)).toContainText([/Sending, \d+%/]);
    await expect.poll(() => service.contents).toEqual([NAME]);

    // The open panel covers the page, so the person locks in a second tab.
    const second = await page.context().newPage();
    await openDocuments(second);
    await second.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page).toHaveURL(/\/unlock$/);
    await expect(page.getByRole("complementary")).toHaveCount(0);
    await expectNowhere(page, "CANARY");
    const kept = await page.evaluate(() =>
      JSON.stringify([
        Object.entries(localStorage),
        Object.entries(sessionStorage),
      ]),
    );
    expect(kept).not.toContain("CANARY");
    // Nothing is sent while the vault is locked.
    expect(service.contents).toEqual([NAME]);

    // The unlock in the second tab opens this one too. The service now takes the content.
    service.ways.delete(NAME);
    service.appState = "OPEN";
    await second.goto("/privacy");
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "opened" });
    });
    await expect.poll(() => service.contents).toEqual([NAME, NAME]);
    // The same upload: the page did not announce the file again.
    expect(service.announced).toEqual([NAME]);
    await expect(page).toHaveURL(/\/documents$/);
    const again = await openPanel(page);
    await expect(rowsOf(again)).toContainText([
      /CANARY-name\.pdf.*Stored\. Not read yet/,
    ]);
    await expect(again.getByRole("status")).toHaveText(
      "1 of 1 sent. 0 not sent.",
    );
  },
);
