import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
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

// The reference has the list of the documents behind the panel. That list comes with another ticket, so
// only the head of the page and the panel can be compared here.

const TAGS = { tag: ["@pr", "@NFR-65"] };
const ALL = ["desktop-light", "desktop-dark", "phone-light"];

test(
  "T-REF-01 the documents page and its upload panel beside the reference",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    for (const name of [
      "TEST-Rechnung-Brille.pdf",
      "TEST-Brief.pdf",
      "TEST-Police.pdf",
    ]) {
      service.ways.set(name, "on its way");
    }
    await service.start(page);
    await openDocuments(page);
    await expect(page.getByRole("main")).toContainText("not ready yet");
    expect(await compareWithReference(page, "p05", "ready")).toEqual(
      ALL.map((view) => `reference-p05-ready-${view}.png`),
    );

    await page.setViewportSize({ width: 1280, height: 900 });
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [
      pdf("TEST-Vertrag.pdf"),
      pdf("TEST-Rechnung-Brille.pdf"),
      pdf("TEST-Brief.pdf"),
      pdf("TEST-Police.pdf"),
      pdf("TEST-Quittung.pdf"),
      heic("TEST-Foto.heic"),
    ]);
    // The largest file that the reference shows is one of 51 MB.
    await withFilesOnDisk(
      [{ name: "TEST-Gross.pdf", bytes: 51_000_000 }],
      async (places) => {
        await chooseFiles(page, panel, places);
        await expect(rowsOf(panel)).toHaveCount(7);
      },
    );
    await expect(rowsOf(panel)).toContainText([
      "Stored. Not read yet",
      "Sending,",
      "Sending,",
      "Sending,",
      "Waits.",
      "Not sent. This is a HEIC photo.",
      "Not sent. This file is larger than",
    ]);
    expect(await compareWithReference(page, "p05", "upload")).toEqual([
      "reference-p05-upload-desktop-light.png",
    ]);
    // The reference has the panel only in the light theme of a desktop. So the other two stand beside
    // the normal state.
    expect(
      await compareWithReference(page, "p05", "ready", "upload-all"),
    ).toEqual(ALL.map((view) => `reference-p05-upload-all-${view}.png`));
  },
);

test(
  "T-REF-01 a full vault in the upload panel beside the reference",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("TEST-Vertrag.pdf", "vault_full");
    await service.start(page);
    await openDocuments(page);
    await page.setViewportSize({ width: 1280, height: 900 });
    const panel = await openPanel(page);
    expectRefusedUpload(page, 422);
    await chooseFiles(page, panel, [pdf("TEST-Vertrag.pdf")]);
    await expect(rowsOf(panel)).toContainText([
      "Not sent. Your vault is full. No more files fit.",
    ]);
    expect(await compareWithReference(page, "p05", "vault-full")).toEqual([
      "reference-p05-vault-full-desktop-light.png",
    ]);
  },
);

test.describe(() => {
  test.use({ locale: "de-CH" });

  test(
    "T-REF-01 the upload panel in German on a phone",
    TAGS,
    async ({ page }) => {
      const service = new UploadService();
      service.ways.set("TEST-Brief.pdf", "on its way");
      await service.start(page);
      await page.setViewportSize({ width: 390, height: 844 });
      await openDocuments(page);
      const panel = await openPanel(page);
      await chooseFiles(page, panel, [
        pdf("TEST-Vertrag.pdf"),
        pdf("TEST-Brief.pdf"),
        heic("TEST-Foto.heic"),
      ]);
      await expect(rowsOf(panel)).toContainText([
        "Gespeichert. Noch nicht gelesen",
        "Wird gesendet,",
        "Nicht gesendet. Das ist ein HEIC-Foto.",
      ]);
      // The reference has no German page, so this picture stands beside the English normal state.
      expect(
        await compareWithReference(page, "p05", "ready", "upload-de"),
      ).toContain("reference-p05-upload-de-phone-light.png");
    },
  );
});
