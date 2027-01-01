import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { openDocuments, rowsOf, UploadService } from "./documents.ts";

test.use({ trace: "off" });

interface Lost {
  at: number;
  before: string;
  ms: number;
  after: string;
}
declare global {
  interface Window {
    TEST_seen: { lost: Lost[]; onBody: string[]; last: string };
  }
}

async function record(page: Page): Promise<void> {
  await page.evaluate(() => {
    const name = (element: Element | null) =>
      element === null || element === document.body
        ? "body"
        : (element.getAttribute("aria-label") ?? element.textContent).slice(0, 40);
    const seen: Window["TEST_seen"] = { lost: [], onBody: [], last: name(document.activeElement) };
    window.TEST_seen = seen;
    let open: Lost | undefined;
    const look = () => {
      const now = name(document.activeElement);
      if (now === "body") {
        if (document.querySelector("[role=complementary]") === null) return;
        open ??= { at: Math.round(performance.now()), before: seen.last, ms: -1, after: "" };
        if (!seen.lost.includes(open)) seen.lost.push(open);
        return;
      }
      if (open !== undefined) {
        open.ms = Math.round(performance.now() - open.at);
        open.after = now;
        open = undefined;
      }
      seen.last = now;
    };
    new MutationObserver(look).observe(document, { childList: true, subtree: true });
    window.addEventListener("focusin", look, true);
    window.addEventListener("focusout", () => queueMicrotask(look), true);
    window.addEventListener(
      "keydown",
      (event) => {
        look();
        if (document.activeElement === document.body && document.querySelector("[role=complementary]"))
          seen.onBody.push(event.key);
      },
      true,
    );
  });
}

const choose = async (page: Page, names: string[]) => {
  const panel = page.getByRole("complementary");
  const waiting = page.waitForEvent("filechooser");
  await panel.getByRole("button", { name: "Choose files" }).focus();
  await page.keyboard.press("Enter");
  await (await waiting).setFiles(
    names.map((name) => ({
      name,
      mimeType: "",
      buffer: Buffer.from(name.includes("Leer") ? "" : "%PDF-1.4 TEST"),
    })),
  );
};

async function start(page: Page, service: UploadService) {
  await service.start(page);
  await openDocuments(page);
  await page.getByRole("button", { name: "Upload documents" }).focus();
  await page.keyboard.press("Enter");
  const panel = page.getByRole("complementary");
  await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();
  await record(page);
  return panel;
}

// The same steps as the red test, but it only looks.
test("loop", async ({ page }) => {
  const service = new UploadService();
  service.ways.set("TEST-2.pdf", "on its way");
  const panel = await start(page, service);
  await choose(page, ["TEST-1.pdf", "TEST-2.pdf", "TEST-Leer.pdf"]);
  await expect(rowsOf(panel)).toHaveCount(3);
  await panel.getByRole("button", { name: "Remove TEST-Leer.pdf" }).focus();
  await page.keyboard.press("Enter");
  await expect(rowsOf(panel)).toHaveCount(2);
  await panel.getByRole("button", { name: "Cancel TEST-2.pdf" }).focus();
  await page.keyboard.press("Space");
  await expect(rowsOf(panel)).toHaveCount(1);
  const storedFirst = await panel.evaluate((element) => element.textContent.includes("Stored"));
  const outside: object[] = [];
  for (let press = 0; press < 12; press += 1) {
    await page.keyboard.press("Tab");
    const at = await panel.evaluate((element) => ({
      isInside: element.contains(document.activeElement),
      last: window.TEST_seen.last,
      stored: element.textContent.includes("Stored"),
    }));
    if (!at.isInside) outside.push({ press, ...at });
  }
  const seen = await page.evaluate(() => window.TEST_seen);
  console.log(`\nSEEN loop ${JSON.stringify({ storedFirst, outside, lost: seen.lost, onBody: seen.onBody })}`);
});

// The file is stored while the focus is on its "Cancel". Where is the focus then, and what does Enter do?
for (const kind of ["place", "enter"]) {
  test(kind, async ({ page }) => {
    const gate = Promise.withResolvers<undefined>();
    const service = new UploadService();
    const panel = await start(page, service);
    await page.route("**/api/uploads/*/content", async (route) => {
      await gate.promise;
      await route.fallback();
    });
    await choose(page, ["TEST-1.pdf"]);
    const cancel = panel.getByRole("button", { name: "Cancel TEST-1.pdf" });
    await cancel.focus();
    await expect(cancel).toBeFocused();
    gate.resolve(undefined);
    await expect(panel.getByRole("button", { name: "Delete TEST-1.pdf" })).toBeVisible();
    await page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))));
    let result = await page.evaluate(() => window.TEST_seen.last);
    if (kind === "enter") {
      await page.keyboard.press("Enter");
      await page.evaluate(() => new Promise((done) => setTimeout(done, 300)));
      const isOpen = (await panel.count()) === 1;
      const asks = (await page.getByRole("alertdialog").count()) + (await page.getByRole("dialog").count());
      result += isOpen ? `, panel open, dialogs ${String(asks)}` : ", panel closed";
    }
    const ms = await page.evaluate(() => window.TEST_seen.lost[0]?.ms ?? 0);
    console.log(`\nSEEN ${kind} ${JSON.stringify({ result, ms })}`);
  });
}
