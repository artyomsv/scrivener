import { pageFaults } from "../../fixtures/accessibility.ts";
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
} from "./documents.ts";
import {
  deleteDialog,
  expectConflict,
  openRename,
  paper,
  unreadable,
  upload,
} from "./documentList.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

const WORDS = {
  en: {
    list: "3 documents",
    many: "120 documents",
    empty: "No documents yet.",
    nameNow: 'The name is now "TEST-Brief der Bank".',
    save: "Save",
    stored: "Stored. Not read yet",
    full: "A file does not fit into your vault any more.",
  },
  de: {
    list: "3 Dokumente",
    many: "120 Dokumente",
    empty: "Noch keine Dokumente.",
    nameNow: "Der Name ist jetzt «TEST-Brief der Bank».",
    save: "Speichern",
    stored: "Gespeichert. Noch nicht gelesen",
    full: "Eine Datei passt nicht mehr in Ihren Tresor.",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the documents page: ${language}`,
      TAGS,
      async ({ page }) => {
        await new UploadService().start(page);
        await openDocuments(page);
        await expect(
          page.getByRole("heading", { level: 2, name: words.list }),
        ).toBeVisible();
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the list with files in work and rows that cannot be read: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        service.list.documents = [
          unreadable(5, "contentDamaged"),
          unreadable(4, "oldKeyMissing"),
          { ...unreadable(3, "contentDamaged"), name: "TEST-Name bleibt" },
          paper(
            2,
            "TEST-Ein-sehr-langer-Name-ohne-Leerzeichen-der-an-keiner-Stelle-umbrechen-kann",
            { readingState: "SPLIT_REVIEW" },
          ),
          paper(1, "TEST-Brief", { readingState: "BLOCKED" }),
        ];
        service.list.work = [
          upload(1, "TEST-Scan.pdf", "READING"),
          upload(2, "TEST-Foto.jpg", "STORED"),
          {
            ...upload(3, "TEST-Kaputt.pdf", "FAILED"),
            problem: "file_damaged",
          },
          upload(4, "TEST-Mehrere.pdf", "SPLIT_REVIEW"),
        ];
        // More pages, so both buttons of the pager are there.
        service.list.total = 120;
        await service.start(page);
        await openDocuments(page);
        await expect(
          page.getByRole("heading", { level: 2, name: words.many }),
        ).toBeVisible();
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the documents page of an empty vault: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        service.list.documents = [];
        await service.start(page);
        await openDocuments(page);
        await expect(
          page.getByRole("heading", { level: 2, name: words.empty }),
        ).toBeVisible();
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the form for a name after a conflict: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        await service.start(page);
        await openDocuments(page);
        const panel = await openRename(page, "TEST-Brief");
        await panel
          .getByRole("textbox", { name: /^Name/ })
          .fill("TEST-Brief vom Amt");
        service.list.renameElsewhere(1, "TEST-Brief der Bank");
        expectConflict(page);
        await panel.getByRole("button", { name: words.save }).click();
        await expect(panel).toContainText(words.nameNow);
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the upload panel with files: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        for (const name of ["TEST-2.pdf", "TEST-3.pdf", "TEST-4.pdf"]) {
          service.ways.set(name, "on its way");
        }
        service.ways.set("TEST-Voll.pdf", "vault_full");
        await service.start(page);
        await openDocuments(page);
        const panel = await openPanel(page);
        expectRefusedUpload(page, 422);
        // A stored file, three on their way, one that waits, and two refused ones with the notice at the top.
        await chooseFiles(page, panel, [
          pdf("TEST-1.pdf"),
          pdf("TEST-Voll.pdf"),
          pdf("TEST-2.pdf"),
          pdf("TEST-3.pdf"),
          pdf("TEST-4.pdf"),
          pdf("TEST-5.pdf"),
          heic("TEST-Foto-mit-einem-sehr-langen-Namen-ohne-Leerzeichen.heic"),
        ]);
        await expect(rowsOf(panel)).toHaveCount(7);
        await expect(rowsOf(panel).first()).toContainText(words.stored);
        await expect(panel).toContainText(words.full);
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );
  });
}

test(
  "the upload panel works with the keyboard only, and the focus is never lost",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("TEST-2.pdf", "on its way");
    await service.start(page);
    await openDocuments(page);
    const opener = page.getByRole("button", { name: "Upload documents" });
    await opener.focus();
    await page.keyboard.press("Enter");
    const panel = page.getByRole("complementary");
    await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();

    // The drop area is never the only way: the button opens the choice of the device.
    // First the wait, then the focus. Only after a message of Playwright does the browser give the choice to the
    // test, and Playwright does not wait for the answer. A key goes another way and can come first. The answer to
    // "focus" says that the browser has this message too.
    const waiting = page.waitForEvent("filechooser");
    await panel.getByRole("button", { name: "Choose files" }).focus();
    await page.keyboard.press("Enter");
    await (
      await waiting
    ).setFiles(
      ["TEST-1.pdf", "TEST-2.pdf", "TEST-Leer.pdf"].map((name) => ({
        name,
        mimeType: "",
        buffer: Buffer.from(name.includes("Leer") ? "" : "%PDF-1.4 TEST"),
      })),
    );
    await expect(rowsOf(panel)).toHaveCount(3);

    // The button goes away with its row. The focus stays in the list.
    await panel.getByRole("button", { name: "Remove TEST-Leer.pdf" }).focus();
    await page.keyboard.press("Enter");
    await expect(rowsOf(panel)).toHaveCount(2);
    const list = panel.getByRole("list", { name: "Chosen files" });
    await expect(list).toBeFocused();
    await panel.getByRole("button", { name: "Cancel TEST-2.pdf" }).focus();
    await page.keyboard.press("Space");
    await expect(rowsOf(panel)).toHaveCount(1);
    await expect(list).toBeFocused();

    // Tab does not leave the panel.
    for (let press = 0; press < 12; press += 1) {
      await page.keyboard.press("Tab");
      const isInside = await panel.evaluate((element) =>
        element.contains(document.activeElement),
      );
      expect(isInside).toBe(true);
    }
    // Escape closes it, and the focus goes back to the button that opened it. The file stays.
    await page.keyboard.press("Escape");
    await expect(panel).toHaveCount(0);
    await expect(opener).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(rowsOf(panel)).toHaveCount(1);
  },
);

test(
  "a file is stored while the focus is on its button Cancel: the focus stays there, and Enter only asks",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    const stored = Promise.withResolvers<undefined>();
    await page.route("**/api/uploads/*/content", async (route) => {
      await stored.promise;
      await route.fallback();
    });
    await openDocuments(page);
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [pdf("TEST-1.pdf")]);
    await panel.getByRole("button", { name: "Cancel TEST-1.pdf" }).focus();

    // Looks directly after each change of the page, before a key can come and before the next picture. React Aria
    // brings a lost focus back only with that picture, and then to "Close".
    const looks = await panel.evaluateHandle((element) => {
      const places: string[] = [];
      new MutationObserver(() => {
        const { activeElement } = document;
        const isInside = element.contains(activeElement);
        places.push(isInside ? (activeElement?.textContent ?? "") : "lost");
      }).observe(element, { childList: true, subtree: true });
      return places;
    });
    stored.resolve(undefined);
    const button = panel.getByRole("button", { name: "Delete TEST-1.pdf" });
    await expect(button).toBeFocused();
    const places = await looks.jsonValue();
    expect(places).toContain("Delete");
    expect(places).not.toContain("lost");

    await page.keyboard.press("Enter");
    const dialog = await deleteDialog(page, "Delete TEST-1.pdf?");
    expect(service.list.removals).toEqual([]);
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(button).toBeFocused();
    await expect(rowsOf(panel)).toHaveCount(1);
  },
);
