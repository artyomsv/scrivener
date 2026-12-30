import type { Locator, Page } from "@playwright/test";
import { axeFaults } from "../fixtures/axe.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { openScreen, saveComparison, serveMock, VIEWS } from "./page.ts";

// The upload panel of page P05 (part 08). The component page has no service, so this file
// answers its calls.

const PDF = "%PDF-1.4 TEST";
/** The service takes the first one. The next three stay on their way, so the fifth one waits. */
const FILES = [
  ["TEST-Vertrag.pdf", PDF],
  ["TEST-Rechnung.pdf", PDF],
  ["TEST-Brief.pdf", PDF],
  ["TEST-Police.pdf", PDF],
  ["TEST-Quittung.pdf", PDF],
  ["TEST-Foto.heic", "\0\0\0\u0018ftypheic"],
  ["TEST-Leer.pdf", ""],
] as const;
const STORED = "00000000-0000-4000-8000-000000000001";
const ON_ITS_WAY = "00000000-0000-4000-8000-000000000002";

async function answerUploads(page: Page) {
  await page.route("**/api/me", (route) =>
    route.fulfill({ json: { loginMark: "TEST-mark" } }),
  );
  await page.route("**/api/uploads", (route) => {
    const { name } = route.request().postDataJSON() as { name: string };
    const id = name === FILES[0][0] ? STORED : ON_ITS_WAY;
    return route.fulfill({ status: 201, json: { id } });
  });
  await page.route(`**/api/uploads/${STORED}/content`, (route) =>
    route.fulfill({ json: { id: STORED, readingState: "STORED" } }),
  );
  // No answer: the file stays on its way until the page is closed.
  await page.route(`**/api/uploads/${ON_ITS_WAY}/content`, () => undefined);
}

async function openPanel(
  page: Page,
  { theme = "light", language = "en" } = {},
): Promise<Locator> {
  await answerUploads(page);
  await openScreen(page, "upload", { theme, language });
  await page.getByRole("button", { name: "Open the upload panel" }).click();
  const panel = page.getByRole("complementary");
  await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();
  return panel;
}

async function chooseFiles(page: Page, panel: Locator) {
  const chooser = page.waitForEvent("filechooser");
  await panel
    .getByRole("button", { name: /^(Choose files|Dateien wählen)$/ })
    .click();
  await (
    await chooser
  ).setFiles(
    FILES.map(([name, content]) => ({
      name,
      mimeType: "",
      buffer: Buffer.from(content, "latin1"),
    })),
  );
  const rows = panel.getByRole("listitem");
  await expect(rows).toHaveCount(FILES.length);
  await expect(rows.first()).toContainText(/Stored\.|Gespeichert\./);
  await expect(rows.nth(3)).toContainText(/Sending,|Wird gesendet,/);
  // The pointer would show a button in its state "hovered".
  await page.mouse.move(0, 0);
}

test("FR-20: the panel shows the state of each chosen file", async ({
  page,
}) => {
  const panel = await openPanel(page);
  await chooseFiles(page, panel);
  await expect(panel.getByRole("listitem")).toContainText([
    /TEST-Vertrag\.pdf.*Stored\. Not read yet/,
    /TEST-Rechnung\.pdf.*Sending, \d+%/,
    /TEST-Brief\.pdf.*Sending, \d+%/,
    /TEST-Police\.pdf.*Sending, \d+%/,
    /TEST-Quittung\.pdf.*Waits\. 3 files are sent at the same time/,
    /TEST-Foto\.heic.*Not sent\. This is a HEIC photo\. Send a PDF or a JPEG\./,
    /TEST-Leer\.pdf.*Not sent\. This file is empty\./,
  ]);
  await expect(panel.getByRole("status")).toHaveText(
    "1 of 5 sent. 2 not sent.",
  );
});

test("NFR-65: the panel works with the keyboard, and the focus stays in it", async ({
  page,
}) => {
  const panel = await openPanel(page);
  await chooseFiles(page, panel);
  await panel.getByRole("button", { name: "Remove TEST-Leer.pdf" }).focus();
  await page.keyboard.press("Enter");
  await expect(panel.getByRole("listitem")).toHaveCount(FILES.length - 1);
  await expect(panel.getByRole("list", { name: "Chosen files" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(panel).toHaveCount(0);
  const opener = page.getByRole("button", { name: "Open the upload panel" });
  await expect(opener).toBeFocused();
  // The files go on without the panel.
  await page.keyboard.press("Enter");
  await expect(panel.getByRole("listitem")).toHaveCount(FILES.length - 1);
});

for (const { name, theme, width, height } of [
  ...VIEWS,
  { name: "small-light", theme: "light", width: 320, height: 568 },
] as const) {
  for (const language of ["en", "de"]) {
    test(`NFR-65: the panel fits and has no fault for axe: ${name} ${language}`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height });
      const panel = await openPanel(page, { theme, language });
      await chooseFiles(page, panel);
      expect(await axeFaults(page)).toEqual([]);
      const isTooWide = await panel.evaluate(
        (element) => element.scrollWidth > element.clientWidth,
      );
      expect(isTooWide).toBe(false);
    });
  }
}

for (const { name, theme, width } of VIEWS) {
  test(`T-REF-01 upload panel beside the reference: ${name}`, async ({
    page,
  }) => {
    // High enough for all files without scrolling.
    await page.setViewportSize({ width, height: 1400 });
    const panel = await openPanel(page, { theme });
    await chooseFiles(page, panel);
    const built = await page.screenshot();
    await serveMock(page);
    await page.goto(`/mock/desk/index.html?app=1&theme=${theme}#p05-upload`);
    await expect(
      page.getByRole("heading", { name: "Upload documents" }),
    ).toBeVisible();
    await page.evaluate(() => document.fonts.ready.then(() => null));
    const mock = await page.screenshot();
    await saveComparison(page, `compare-upload-${name}`, [mock, built]);
  });
}
