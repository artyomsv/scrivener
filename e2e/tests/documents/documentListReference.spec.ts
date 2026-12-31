import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import {
  documentRows,
  expectConflict,
  expectRefusedList,
  openRename,
  paper,
  unreadable,
  upload,
} from "./documentList.ts";
import { openDocuments, UploadService } from "./documents.ts";

// T-REF-01 for the list of P05. The reference has filters, a preview, a selection and columns for values
// that the service does not give yet, so the built page has fewer parts than the picture beside it.

const TAGS = { tag: ["@pr", "@NFR-65"] };
const ALL = ["desktop-light", "desktop-dark", "phone-light"];

const STATES = ["READ", "READ", "READING", "STORED", "FAILED", "READ"];
const NAMES = [
  "TEST-Lohnausweis-P1-Scan",
  "TEST-Kinderbetreuung",
  "TEST-Lohnausweis-P1",
  "TEST-Lohnausweis-P2",
  "TEST-Saeule-3a",
  "TEST-Schuldzins",
  "TEST-Steuerauszug",
  "TEST-Zinsausweis",
  "TEST-Kostenuebersicht",
  "TEST-Praemien-P1",
  "TEST-Zahnarztrechnung",
  "TEST-Brief",
];

function manyDocuments() {
  return NAMES.map((name, index) =>
    paper(NAMES.length - index, name, {
      readingState: STATES[index % STATES.length] ?? "READ",
    }),
  );
}

test(
  "T-REF-01 the list of the documents beside the reference",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = manyDocuments();
    service.list.work = [
      upload(1, "TEST-Scan.pdf", "READING"),
      upload(2, "TEST-Foto.jpg", "STORED"),
      { ...upload(3, "TEST-Kaputt.pdf", "FAILED"), problem: "file_damaged" },
      upload(4, "TEST-Mehrere.pdf", "SPLIT_REVIEW"),
    ];
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toHaveCount(NAMES.length);
    await expect(page.getByRole("main")).toContainText("In work (4):");
    expect(await compareWithReference(page, "p05", "ready")).toEqual(
      ALL.map((view) => `reference-p05-ready-${view}.png`),
    );
    // The last view is the phone: each document is a card there, and no table is left.
    await expect(page.getByRole("table")).toHaveCount(0);
    await expect(
      page
        .getByRole("list", { name: "Documents, newest first" })
        .getByRole("listitem"),
    ).toHaveCount(NAMES.length);
  },
);

test(
  "T-REF-01 the empty, loading and failed list beside the reference",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [];
    await service.start(page);
    await openDocuments(page);
    await expect(
      page.getByRole("heading", { level: 2, name: "No documents yet." }),
    ).toBeVisible();
    expect(await compareWithReference(page, "p05", "empty")).toEqual([
      "reference-p05-empty-desktop-light.png",
    ]);

    service.list.way = "error";
    expectRefusedList(page);
    await page.reload();
    await expect(page.getByRole("main")).toContainText(
      "The list cannot be shown.",
    );
    // The text sends the person to "Details", so the picture has them.
    await expect(page.getByRole("main").locator("summary")).toContainText(
      "Details",
    );
    expect(await compareWithReference(page, "p05", "error")).toEqual([
      "reference-p05-error-desktop-light.png",
    ]);

    service.list.way = "late";
    await page.reload();
    await expect(
      page.getByRole("heading", { level: 1, name: "Documents" }),
    ).toBeVisible();
    // The grey rows come only after a short wait.
    await expect(page.getByRole("status")).toContainText("Loading");
    expect(await compareWithReference(page, "p05", "loading")).toEqual([
      "reference-p05-loading-desktop-light.png",
    ]);
    service.list.documents = manyDocuments();
    service.list.ready.resolve(undefined);
    await expect(documentRows(page)).toHaveCount(NAMES.length);
  },
);

test(
  "T-REF-01 the form for a name, after somebody else gave another one",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = manyDocuments();
    await service.start(page);
    await page.setViewportSize({ width: 1280, height: 900 });
    await openDocuments(page);
    const panel = await openRename(page, "TEST-Brief");
    await panel
      .getByRole("textbox", { name: /^Name/ })
      .fill("TEST-Brief vom Amt");
    service.list.renameElsewhere(1, "TEST-Brief der Bank");
    expectConflict(page);
    await panel.getByRole("button", { name: "Save" }).click();
    await expect(panel).toContainText('The name is now "TEST-Brief der Bank".');
    // The reference has no form for the name alone. Its nearest state is the page with an open side panel.
    expect(
      await compareWithReference(page, "p05", "upload", "rename-conflict"),
    ).toEqual(["reference-p05-rename-conflict-desktop-light.png"]);
  },
);

test.describe(() => {
  test.use({ locale: "de-CH" });

  test("T-REF-01 the list in German on a phone", TAGS, async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [
      ...manyDocuments().slice(0, 4),
      unreadable(99, "contentDamaged"),
    ];
    service.list.work = [upload(1, "TEST-Scan.pdf", "READING")];
    await service.start(page);
    await page.setViewportSize({ width: 390, height: 844 });
    await openDocuments(page);
    await expect(page.getByRole("main")).toContainText("5 Dokumente");
    await expect(page.getByRole("main")).toContainText(
      "Dieses Dokument ist nicht lesbar.",
    );
    // The reference has no German page, so this picture stands beside the English normal state. The
    // heading of the page must not break inside a word any more.
    expect(
      await compareWithReference(page, "p05", "ready", "list-de"),
    ).toContain("reference-p05-list-de-phone-light.png");
  });
});
