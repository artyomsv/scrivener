import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  chooseFiles,
  openDocuments,
  rowsOf,
  withFilesOnDisk,
} from "./documents.ts";
import { makeVault } from "./newVault.ts";

// The upload panel with the real service: the acceptance of build slice 9 (part 08, section 22).

/** The first bytes are enough for the service. The reading comes later and is not a part of this test. */
const GOOD = [
  { name: "TEST-Vertrag.pdf", content: "%PDF-1.4 TEST" },
  { name: "TEST-Foto.jpg", content: "\u00ff\u00d8\u00ff\u00e0 TEST" },
  { name: "TEST-Scan.png", content: "\u0089PNG\r\n\u001a\n TEST" },
];
const NAMES = GOOD.map(({ name }) => name).sort();

interface Upload {
  name?: string;
  readingState?: string;
}

interface UploadPage {
  items: Upload[];
  total: number;
}

/**
 * All uploads that the service lists. It lists an upload until it is read, and a list ends at "total":
 * a page can be shorter than its limit.
 */
function listUploads(page: Page): Promise<Upload[]> {
  return page.evaluate(async () => {
    const all: Upload[] = [];
    for (;;) {
      const answer = await fetch(`/api/uploads?offset=${String(all.length)}`);
      if (!answer.ok)
        throw new Error(`The list answers ${String(answer.status)}`);
      const { items, total } = (await answer.json()) as UploadPage;
      all.push(...items);
      if (all.length >= total || items.length === 0) return all;
    }
  });
}

test(
  "T-UPL-01 of 5 TEST- files, one too large and one of a wrong type, 3 are stored and 2 show one reason each",
  { tag: ["@pr", "@FR-20"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    await test.step("the user makes a vault", () =>
      makeVault(page, user, vaultCode));

    /** The address of each call from here on. A query would be a part of it. */
    const addresses: string[] = [];
    page.on("request", (request) => {
      addresses.push(decodeURIComponent(request.url()));
    });

    await test.step("5 files are chosen at once", async () => {
      await openDocuments(page);
      // A new vault has no document. Its page has the drop area itself, and the files open the panel.
      await expect(
        page.getByRole("heading", { level: 2, name: "No documents yet." }),
      ).toBeVisible();
      const panel = page.getByRole("complementary");
      const config = await page.request.get("/api/public-config");
      const { limits } = (await config.json()) as {
        limits: { fileBytes: number };
      };
      const megabytes = Math.floor(limits.fileBytes / 1_000_000);
      const [first, second, third] = GOOD;
      if (!first || !second || !third) throw new Error("No files");
      await withFilesOnDisk(
        [
          first,
          { name: "TEST-Gross.pdf", bytes: limits.fileBytes + 1 },
          second,
          { name: "TEST-Notiz.txt", content: "TEST" },
          third,
        ],
        async (places) => {
          await chooseFiles(page, page.getByRole("main"), places);
          await expect(rowsOf(panel)).toContainText([
            /TEST-Vertrag\.pdf.*Stored\. Not read yet/,
            new RegExp(
              `TEST-Gross\\.pdf.*Not sent\\. This file is larger than ${String(megabytes)} MB\\.`,
            ),
            /TEST-Foto\.jpg.*Stored\. Not read yet/,
            /TEST-Notiz\.txt.*Not sent\. Only PDF, JPEG and PNG are possible\./,
            /TEST-Scan\.png.*Stored\. Not read yet/,
          ]);
        },
      );
      await expect(panel.getByRole("status")).toHaveText(
        "3 of 3 sent. 2 not sent.",
      );
    });

    await test.step("the service has the 3 good files and no other one", async () => {
      const uploads = await listUploads(page);
      expect(uploads.map(({ name }) => name).sort()).toEqual(NAMES);
      for (const { readingState } of uploads) {
        expect(readingState).not.toBe("RECEIVING");
      }
    });

    // The name of a file is content of the vault.
    const named = addresses.filter(
      (address) =>
        address.includes("TEST-") ||
        (address.includes("/api/") && /\.(?:pdf|jpg|png|txt)/i.test(address)),
    );
    expect(named).toEqual([]);
    expect(
      addresses.filter((address) => address.endsWith("/content")),
    ).toHaveLength(3);
    expect(await vaultCode.places()).toEqual([]);
    // The page keeps the files only in its memory: no name stays in the browser after the page.
    const kept = await page.evaluate(() =>
      JSON.stringify([
        Object.entries(localStorage),
        Object.entries(sessionStorage),
        document.cookie,
        history.state,
        window.name,
      ]),
    );
    expect(kept).not.toMatch(/TEST-(?:Vertrag|Foto|Scan|Gross|Notiz)/);
  },
);
