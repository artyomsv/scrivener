import { expect, test } from "../../fixtures/listeners.ts";
import {
  chooseFiles,
  expectRefusedUpload,
  heic,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
  withFilesOnDisk,
} from "./documents.ts";

// The upload panel of page P05 (part 08) in the real app. This file answers the calls of an upload, so
// each state of a file can be shown. uploadFiles.spec.ts sends files to the real service.

const TAGS = { tag: ["@pr", "@FR-20"] };
const REMOVED = "Files were removed because the login changed.";

test(
  "T-UPL-01 each file shows its state, and each refused one has one reason",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    for (const name of ["TEST-2.pdf", "TEST-3.pdf", "TEST-4.pdf"]) {
      service.ways.set(name, "on its way");
    }
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    await expect(panel).toContainText(
      /PDF, JPEG, PNG\. Max \d+ MB and \d+ pages per file, \d+ files at once\./,
    );
    await chooseFiles(page, panel, [
      pdf("TEST-1.pdf"),
      pdf("TEST-2.pdf"),
      pdf("TEST-3.pdf"),
      pdf("TEST-4.pdf"),
      pdf("TEST-5.pdf"),
      heic("TEST-Foto.heic"),
      { name: "TEST-Leer.pdf", content: "" },
      { name: "TEST-Notiz.txt", content: "TEST" },
    ]);
    await expect(rowsOf(panel)).toContainText([
      /TEST-1\.pdf.*Stored\. Not read yet/,
      /TEST-2\.pdf.*Sending, \d+%/,
      /TEST-3\.pdf.*Sending, \d+%/,
      /TEST-4\.pdf.*Sending, \d+%/,
      /TEST-5\.pdf.*Waits\. 3 files are sent at the same time/,
      /TEST-Foto\.heic.*Not sent\. This is a HEIC photo\. Send a PDF or a JPEG\./,
      /TEST-Leer\.pdf.*Not sent\. This file is empty\./,
      /TEST-Notiz\.txt.*Not sent\. Only PDF, JPEG and PNG are possible\./,
    ]);
    await expect(panel.getByRole("status")).toHaveText(
      "1 of 5 sent. 3 not sent.",
    );
    // The page has refused three files itself, and the fifth one waits for a place.
    expect(service.announced).toEqual([
      "TEST-1.pdf",
      "TEST-2.pdf",
      "TEST-3.pdf",
      "TEST-4.pdf",
    ]);
    // A place gets free, and the file that waits takes it.
    await panel.getByRole("button", { name: "Cancel TEST-2.pdf" }).click();
    await expect(rowsOf(panel)).toHaveCount(7);
    await expect(panel.getByRole("status")).toHaveText(
      "2 of 4 sent. 3 not sent.",
    );
  },
);

test(
  "T-UPL-01 a file over the limit is refused before the first request",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    const config = await page.request.get("/api/public-config");
    const { limits } = (await config.json()) as {
      limits: { fileBytes: number };
    };
    const megabytes = Math.floor(limits.fileBytes / 1_000_000);
    await withFilesOnDisk(
      [
        { name: "TEST-Grenze.pdf", bytes: limits.fileBytes + 1 },
        pdf("TEST-Klein.pdf"),
      ],
      async (places) => {
        await chooseFiles(page, panel, places);
        await expect(rowsOf(panel)).toContainText([
          new RegExp(
            `TEST-Grenze\\.pdf.*Not sent\\. This file is larger than ${String(megabytes)} MB\\.`,
          ),
          /TEST-Klein\.pdf.*Stored\. Not read yet/,
        ]);
      },
    );
    expect(service.announced).toEqual(["TEST-Klein.pdf"]);
  },
);

test(
  "after state_conflict the page reads the upload and shows the file as stored",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("TEST-Vertrag.pdf", "conflict");
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    expectRefusedUpload(page, 409);
    await chooseFiles(page, panel, [pdf("TEST-Vertrag.pdf")]);
    await expect(rowsOf(panel)).toContainText([
      /TEST-Vertrag\.pdf.*Stored\. Not read yet/,
    ]);
    await expect(panel.getByRole("status")).toHaveText(
      "1 of 1 sent. 0 not sent.",
    );
    expect(service.reads).toBe(1);
    expect(service.announced).toEqual(["TEST-Vertrag.pdf"]);
  },
);

test(
  "no name of a file stays in the storage of the browser",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [
      pdf("CANARY-kept.pdf"),
      { name: "CANARY-kept-leer.pdf", content: "" },
    ]);
    await expect(rowsOf(panel)).toContainText([
      /CANARY-kept\.pdf.*Stored\. Not read yet/,
      /CANARY-kept-leer\.pdf.*Not sent\. This file is empty\./,
    ]);
    // The files live only in the memory of the page. A line in the console makes each test red.
    const kept = await page.evaluate(async () =>
      JSON.stringify([
        Object.entries(localStorage),
        Object.entries(sessionStorage),
        document.cookie,
        history.state,
        window.name,
        (await indexedDB.databases()).length,
        (await caches.keys()).length,
      ]),
    );
    expect(kept).not.toContain("CANARY");
    expect(kept).toContain(",0,0]");
  },
);

test(
  "a file without room stands at the top of the panel and in its row, and nothing calls the vault full",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("TEST-Voll.pdf", "vault_full");
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    expectRefusedUpload(page, 422);
    await chooseFiles(page, panel, [
      pdf("TEST-Voll.pdf"),
      pdf("TEST-Brief.pdf"),
    ]);
    await expect(rowsOf(panel)).toContainText([
      "Not sent. This file does not fit into your vault any more.",
      "Stored. Not read yet",
    ]);
    await expect(
      panel.getByRole("strong").filter({
        hasText: "A file does not fit into your vault any more.",
      }),
    ).toBeVisible();
    // The service refuses this one file. A smaller one can still fit.
    await expect(panel).not.toContainText(/is full/i);
    // The app cannot delete a year yet, so the panel does not send the person to "delete, or export".
    // The row of a stored file has its own button "Delete".
    await expect(panel).not.toContainText(/export|delete documents/i);
  },
);

test(
  "more files than the limit: none is taken, and the limit stands at the top",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    // The real limit is 100 files. The page reads this one.
    await page.route("**/api/public-config", async (route) => {
      const response = await route.fetch();
      const json = (await response.json()) as {
        limits: { filesPerUpload: number };
      };
      json.limits.filesPerUpload = 2;
      await route.fulfill({ response, json });
    });
    await openDocuments(page);
    const panel = await openPanel(page);
    await expect(panel).toContainText("2 files at once.");
    await chooseFiles(page, panel, [
      pdf("TEST-1.pdf"),
      pdf("TEST-2.pdf"),
      pdf("TEST-3.pdf"),
    ]);
    await expect(panel).toContainText(
      "Max 2 files at once. No file was taken.",
    );
    await expect(rowsOf(panel)).toHaveCount(0);
    expect(service.announced).toEqual([]);
    await chooseFiles(page, panel, [pdf("TEST-1.pdf"), pdf("TEST-2.pdf")]);
    await expect(rowsOf(panel)).toHaveCount(2);
    await expect(panel).not.toContainText("No file was taken.");
  },
);

test(
  "after another login in another tab the panel shows no old file and says so",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("CANARY-name.pdf", "on its way");
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [
      pdf("CANARY-name.pdf"),
      { name: "CANARY-leer.pdf", content: "" },
    ]);
    await expect(rowsOf(panel)).toHaveCount(2);
    await expect(panel).not.toContainText(REMOVED);

    // Another person logs in and unlocks in a second tab. All tabs have one login.
    service.loginMark = "TEST-mark-b";
    const second = await page.context().newPage();
    await second.goto("/privacy");
    await second.evaluate(() => {
      new BroadcastChannel("docvault").postMessage({ type: "opened" });
    });

    await expect(panel).toContainText(REMOVED);
    await expect(rowsOf(panel)).toHaveCount(0);
    await expect(panel.getByRole("status")).toHaveText(
      "0 of 0 sent. 0 not sent.",
    );
    // Not a name and not a number of the files of the other person, also not for a screen reader.
    await expect
      .poll(() => page.evaluate(() => document.body.textContent))
      .not.toContain("CANARY");
    // The files of the new login are sent, and the sentence goes away.
    await chooseFiles(page, panel, [pdf("TEST-Brief.pdf")]);
    await expect(rowsOf(panel)).toContainText([/Stored\. Not read yet/]);
    await expect(panel).not.toContainText(REMOVED);
    expect(service.announced).toEqual(["CANARY-name.pdf", "TEST-Brief.pdf"]);
  },
);

test.describe(() => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 844 } });

  test(
    "T-UPL-01 a phone has the photo button, and a HEIC photo names it",
    TAGS,
    async ({ page, browserName }) => {
      const service = new UploadService();
      await service.start(page);
      await openDocuments(page);
      const panel = await openPanel(page);
      // The page asks the same question. Not each browser of the full run says yes for a made touch screen.
      const hasFinger = await page.evaluate(
        () => matchMedia("(pointer: coarse)").matches,
      );
      if (browserName === "chromium") expect(hasFinger).toBe(true);
      const photo = panel.getByRole("button", { name: "Take a photo" });
      await expect(photo).toHaveCount(hasFinger ? 1 : 0);
      await chooseFiles(page, panel, [heic("TEST-Foto.heic")]);
      await expect(rowsOf(panel)).toContainText([
        hasFinger
          ? 'Not sent. This is a HEIC photo. Take the photo with "Take a photo" on this page, or send a PDF or a JPEG.'
          : "Not sent. This is a HEIC photo. Send a PDF or a JPEG.",
      ]);
      // The panel is the whole page of a phone.
      const { width } = (await panel.boundingBox()) ?? { width: 0 };
      expect(width).toBe(390);
    },
  );
});
