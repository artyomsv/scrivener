import type { Page } from "@playwright/test";
import { expectSignedIn, signIn } from "../../fixtures/login.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  keyFields,
  keySheet,
  newCodeField,
  press,
  showCode,
  stepHeading,
} from "../setup/setup.ts";
import {
  chooseFiles,
  openDocuments,
  openPanel,
  rowsOf,
  withFilesOnDisk,
} from "./documents.ts";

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
    await test.step("the user makes a vault", async () => {
      await signIn(page, user);
      await showCode(page);
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(
        stepHeading(page, "Enter the code that you saved"),
      ).toBeFocused();
      await vaultCode.enter(
        page.getByLabel("Vault code", { exact: true }),
        "password app",
      );
      await press(page, "Check the code");
      await press(page, "Show my recovery key");
      await vaultCode.readSheet(keySheet(page));
      await press(page, "I have the key on paper");
      await expect(
        stepHeading(page, "Type the key from the paper"),
      ).toBeFocused();
      await vaultCode.enterKey(keyFields(page), "paste");
      await press(page, "Check the key");
      await page
        .getByRole("checkbox", { name: "I understand this" })
        .press("Space");
      await press(page, "Open my vault");
      await expectSignedIn(page, user);
    });

    /** The address of each call from here on. A query would be a part of it. */
    const addresses: string[] = [];
    page.on("request", (request) => {
      addresses.push(decodeURIComponent(request.url()));
    });

    await test.step("5 files are chosen at once", async () => {
      await openDocuments(page);
      const panel = await openPanel(page);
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
          await chooseFiles(page, panel, places);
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
