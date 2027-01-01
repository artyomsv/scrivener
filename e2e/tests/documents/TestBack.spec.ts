import { expect, test } from "../../fixtures/listeners.ts";
import { chooseFiles, openDocuments, openPanel, pdf, rowsOf, UploadService } from "./documents.ts";
import { deleteDialog } from "./documentList.ts";
test.use({ trace: "off" });
const TAGS = { tag: ["@pr"] };
test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    const log: string[] = [];
    (window as unknown as { TEST_log: string[] }).TEST_log = log;
    const name = (e: unknown) => {
      if (e === null || e === undefined) return String(e);
      if (e === document) return "document";
      if (e === window) return "window";
      const el = e as HTMLElement;
      return el.tagName + ":" + (el.getAttribute("aria-label") ?? el.textContent ?? "").slice(0, 24) + (el.isConnected ? "" : " (gone)");
    };
    const note = (what: string) => {
      log.push(Math.round(performance.now()) + " " + what + " | active " + name(document.activeElement) + (document.hasFocus() ? "" : " | window without focus"));
      if (log.length > 120) log.shift();
    };
    for (const type of ["focusin", "focusout"]) {
      window.addEventListener(type, (e) => note(type + " " + name(e.target) + " to/from " + name((e as FocusEvent).relatedTarget)), true);
    }
    window.addEventListener("focus", (e) => { if (e.target === window) note("window focus"); }, true);
    window.addEventListener("blur", (e) => { if (e.target === window) note("window blur"); }, true);
    window.addEventListener("keydown", (e) => note("keydown " + e.key + " at " + name(e.target)), true);
    const focus = HTMLElement.prototype.focus;
    HTMLElement.prototype.focus = function (this: HTMLElement, options?: FocusOptions) {
      note("focus() on " + name(this));
      focus.call(this, options);
      note("after focus()");
    };
    const raf = window.requestAnimationFrame.bind(window);
    let id = 0;
    window.requestAnimationFrame = (go) => {
      const mine = ++id;
      const hot = document.querySelector("[role=complementary],[role=dialog]") === null || log.at(-1)?.includes("keydown Escape") === true;
      if (hot) note("raf " + mine + " asked");
      return raf((t) => { if (hot) note("raf " + mine + " runs"); go(t); });
    };
    const layers = () => document.querySelectorAll("[role=complementary]").length + "/" + document.querySelectorAll("[role=dialog]").length;
    let before = "";
    new MutationObserver(() => {
      const now = layers() + (document.querySelector("[inert]") ? " inert" : "");
      if (now !== before) note("layers " + now);
      before = now;
    }).observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ["inert", "aria-hidden"] });
  });
});
test.afterEach(async ({ page }, info) => {
  if (info.status === info.expectedStatus) return;
  const log = await page.evaluate(() => {
    const e = document.activeElement;
    return [...(window as unknown as { TEST_log: string[] }).TEST_log.slice(-45), "END active " + (e?.tagName ?? "none") + " " + (e?.getAttribute("aria-label") ?? e?.textContent ?? "").slice(0, 30) + " t " + String(Math.round(performance.now()))];
  });
  console.log("\n" + log.map((each) => "BACK " + info.title.slice(0, 12) + " " + String(info.repeatEachIndex) + " " + each).join("\n"));
});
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
