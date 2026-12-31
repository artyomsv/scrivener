import type { Page } from "@playwright/test";
import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { deleteDialog, expectConflict, idOf, openRename } from "./documentList.ts";
import { chooseFiles, openDocuments, openPanel, pdf, rowsOf, UploadService } from "./documents.ts";

// Trial only. Says which element has a size that the browser could not deliver.
test.use({ trace: "off" });

async function spy(page: Page): Promise<void> {
  await page.addInitScript(() => {
    const Real = window.ResizeObserver;
    const log: string[] = [];
    const targets = new Map<Element, string>();
    const pic = { n: 0 };
    const tick = () => { pic.n += 1; requestAnimationFrame(tick); };
    requestAnimationFrame(tick);
    const name = (e: Element) => `${e.localName}.${(e.getAttribute("class") ?? "").split(" ")[0]}#${e.closest("[role=dialog],[role=complementary]")?.getAttribute("role") ?? "page"}`;
    const size = (e: Element) => { const r = e.getBoundingClientRect(); const h = e as HTMLElement; return `${r.width}x${r.height} client ${h.clientWidth}x${h.clientHeight} scroll ${h.scrollWidth}x${h.scrollHeight} role=${e.getAttribute("role")}`; };
    const where = () => `pic ${pic.n} win ${innerWidth}x${innerHeight} sheets ${document.adoptedStyleSheets.length} forced ${matchMedia("(forced-colors: active)").matches} dark ${matchMedia("(prefers-color-scheme: dark)").matches}`;
    window.ResizeObserver = class extends Real {
      constructor(call: ResizeObserverCallback) {
        super((entries, observer) => {
          for (const e of entries) { const s = `${e.contentRect.width}x${e.contentRect.height}`; targets.set(e.target, s); log.push(`${where()} | told ${name(e.target)} ${s} | now ${size(e.target)}`); }
          call(entries, observer);
          queueMicrotask(() => { queueMicrotask(() => { for (const e of entries) log.push(`${where()} | after react ${name(e.target)} ${size(e.target)}`); }); });
        });
      }
      override observe(t: Element, o?: ResizeObserverOptions) { targets.set(t, "new"); log.push(`${where()} | observe ${name(t)} ${size(t)}`); super.observe(t, o); }
      override unobserve(t: Element) { targets.delete(t); super.unobserve(t); }
    };
    window.addEventListener("error", (e) => {
      const lines = [`UNDELIVERED ${e.message} ${where()}`, ...log.slice(-14).map((l) => `  ${l}`)];
      for (const [t, told] of targets) if (t.isConnected) { const c = getComputedStyle(t); lines.push(`  watched ${name(t)} told ${told} is ${c.width} x ${c.height} | ${size(t)}`); }
      const all = (window as unknown as { probe: string[] }); all.probe = [...(all.probe ?? []), ...lines];
    });
  });
}
async function tell(page: Page, title: string) {
  const lines = await page.evaluate(() => (window as unknown as { probe?: string[] }).probe ?? ["nothing undelivered"]);
  for (const l of lines) console.log(`PROBE ${title} ${l}`);
}
for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    test(`probe rename ${language}`, async ({ page }) => {
      await spy(page);
      const service = new UploadService();
      await service.start(page);
      await openDocuments(page);
      const panel = await openRename(page, "TEST-Brief");
      await panel.getByRole("textbox", { name: /^Name/ }).fill("TEST-Brief vom Amt");
      service.list.renameElsewhere(1, "TEST-Brief der Bank");
      expectConflict(page);
      await panel.getByRole("button", { name: /^(Save|Speichern)$/ }).click();
      await expect(panel).toContainText("TEST-Brief der Bank");
      expect(await pageFaults(page, "P05")).toEqual([]);
      await tell(page, `${test.info().project.name} rename ${language}`);
    });
    test(`probe delete ${language}`, async ({ page }) => {
      await spy(page);
      const service = new UploadService();
      service.madeOf = [idOf(1), idOf(2)];
      const answer = Promise.withResolvers<undefined>();
      service.readWaits = answer.promise;
      await service.start(page);
      await openDocuments(page);
      const panel = await openPanel(page);
      await chooseFiles(page, panel, [pdf("TEST-Brief.pdf")]);
      await rowsOf(panel).getByRole("button", { name: /^(Delete|.* löschen$)/ }).click();
      const dialog = await deleteDialog(page, language === "en" ? "Delete TEST-Brief.pdf?" : "TEST-Brief.pdf löschen?");
      await expect(dialog.getByRole("status")).toBeVisible();
      expect(await pageFaults(page, "P05")).toEqual([]);
      await tell(page, `${test.info().project.name} delete-reading ${language}`);
      answer.resolve(undefined);
      await expect(dialog.getByRole("button", { name: language === "en" ? "Delete file and 2 documents" : "Datei und 2 Dokumente löschen" })).toBeEnabled();
      expect(await pageFaults(page, "P05")).toEqual([]);
      await tell(page, `${test.info().project.name} delete-read ${language}`);
    });
  });
}
