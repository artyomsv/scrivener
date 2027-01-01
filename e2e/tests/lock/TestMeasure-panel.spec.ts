import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { openDocuments, UploadService } from "../documents/documents.ts";

// Trial, never merge. Why does the panel stay after Escape?
test.use({ trace: "off", screenshot: "off" });
const ROUNDS = 100;

async function watch(page: Page): Promise<void> {
  await page.addInitScript(() => {
    const trail: unknown[] = [];
    (window as unknown as { trail: unknown[] }).trail = trail;
    const note = (...words: unknown[]) => {
      trail.push([Math.round(performance.now() * 10) / 10, ...words]);
    };
    for (const type of ["transitionrun", "transitionstart", "transitionend", "transitioncancel"]) {
      document.addEventListener(
        type,
        (event) => {
          const { propertyName, target } = event as TransitionEvent;
          if (propertyName === "opacity") note(type, (target as Element).className.slice(0, 20));
        },
        { capture: true },
      );
    }
    window.addEventListener("keydown", (event) => { note("key", event.key); }, { capture: true });
    window.addEventListener("blur", () => { note("blur"); });
    window.addEventListener("focus", () => { note("focus"); });
    const real = Object.getOwnPropertyDescriptor(Animation.prototype, "finished");
    Object.defineProperty(Animation.prototype, "finished", {
      configurable: true,
      get(this: Animation) {
        const promise = real?.get?.call(this) as Promise<unknown>;
        note("asked for the end", this.playState, String(this.currentTime), this.pending);
        promise.then(
          () => { note("the end came", this.playState, String(this.currentTime)); },
          (fault: unknown) => { note("the end failed", String(fault), this.playState); },
        );
        return promise;
      },
    });
    new MutationObserver((records) => {
      for (const { target, attributeName } of records) note(attributeName, (target as Element).getAttribute(attributeName ?? ""));
    }).observe(document, { subtree: true, attributes: true, attributeFilter: ["data-entering", "data-exiting"] });
  });
}

for (const how of ["choice", "plain", "choice without fade at the end"] as const) {
  test(`TEST-escape-${how}`, async ({ page }) => {
    test.setTimeout(900_000);
    await watch(page);
    await new UploadService().start(page);
    await openDocuments(page);
    if (how === "choice without fade at the end") {
      await page.evaluate(() => {
        const sheet = new CSSStyleSheet();
        sheet.replaceSync("[data-exiting] { transition: none !important; }");
        document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
      });
    }
    page.on("filechooser", () => undefined);
    let stuck = 0;
    let waited = 0;
    for (let round = 0; round < ROUNDS; round += 1) {
      await page.evaluate(() => (window as unknown as { trail: unknown[] }).trail.splice(0));
      await page.getByRole("button", { name: "Upload documents" }).focus();
      await page.keyboard.press("Enter");
      const panel = page.getByRole("complementary");
      await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();
      if (how !== "plain") {
        await panel.getByRole("button", { name: "Choose files" }).focus();
        await page.keyboard.press("Enter");
      }
      await page.keyboard.press("Escape");
      const gone = await expect(panel).toHaveCount(0, { timeout: 3000 }).then(() => true, () => false);
      const early = await page.evaluate(() =>
        (window as unknown as { trail: unknown[][] }).trail.some((each) => each[1] === "asked for the end"),
      );
      if (early) waited += 1;
      if (gone) continue;
      stuck += 1;
      const state = await page.evaluate(async () => {
        const place = document.querySelector("section[role=complementary]")?.parentElement?.parentElement;
        const look = () => ({
          data: place?.getAttributeNames().filter((name) => name.startsWith("data-")),
          opacity: place && getComputedStyle(place).opacity,
          animations: place?.getAnimations().map((a) => [a.playState, String(a.currentTime), a.pending]),
          time: String(document.timeline.currentTime),
          isThere: place?.isConnected,
        });
        const before = look();
        let frames = 0;
        const count = () => { frames += 1; requestAnimationFrame(count); };
        requestAnimationFrame(count);
        await new Promise((resolve) => setTimeout(resolve, 1000));
        return JSON.stringify({ before, frames, after: look(), visible: document.visibilityState, hasFocus: document.hasFocus(), trail: (window as unknown as { trail: unknown[] }).trail });
      });
      if (stuck <= 4) console.log(`STUCK ${how} round ${String(round)} ${state}`);
      await page.keyboard.press("Escape");
      const second = await expect(panel).toHaveCount(0, { timeout: 3000 }).then(() => true, () => false);
      if (stuck <= 4) console.log(`  a second Escape closes: ${String(second)}`);
      if (!second) {
        await page.reload();
        await openDocuments(page);
      }
    }
    console.log(`RESULT escape-${how}: ${String(stuck)} of ${String(ROUNDS)} stuck; the page waited for a fade in ${String(waited)}`);
  });
}
