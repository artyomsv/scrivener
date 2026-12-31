import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { openDocuments, UploadService } from "./documents.ts";

// Trial, never merge.
test.use({ trace: "off", screenshot: "off" });

type Note = (string | number | boolean)[];
type Log = [number, string, string, string, string][];
const wire = (): Log => (globalThis as unknown as { __trialLog: Log }).__trialLog;

async function watch(page: Page): Promise<void> {
  await page.addInitScript(() => {
    const trail: unknown[] = [];
    (window as unknown as { trail: unknown[] }).trail = trail;
    for (const type of ["keydown", "keyup", "click", "cancel", "change", "focusin"]) {
      window.addEventListener(
        type,
        (event) => {
          const target = event.target as HTMLElement;
          trail.push([
            Math.round(performance.now() * 10) / 10,
            type,
            (event as KeyboardEvent).key ?? "",
            target.tagName + ":" + (target.textContent ?? "").slice(0, 16),
            event.isTrusted,
            (event as KeyboardEvent).repeat ?? false,
            navigator.userActivation?.isActive ?? "none",
          ]);
        },
        { capture: true },
      );
    }
  });
}

const take = (page: Page): Promise<Note[]> =>
  page.evaluate(() => (window as unknown as { trail: Note[] }).trail.splice(0));

async function open(page: Page) {
  await page.getByRole("button", { name: "Upload documents" }).focus();
  await page.keyboard.press("Enter");
  const panel = page.getByRole("complementary");
  await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();
  return panel;
}

async function close(page: Page) {
  await page.keyboard.press("Escape");
  await expect(page.getByRole("complementary")).toHaveCount(0);
}

const ROUNDS = 100;

for (const order of ["old", "new"] as const) {
  test(`TEST-wire-${order}`, { tag: "@pr" }, async ({ page }) => {
    test.setTimeout(600_000);
    await watch(page);
    await new UploadService().start(page);
    await openDocuments(page);
    let missed = 0;
    let late = 0;
    const gaps: number[] = [];
    for (let round = 0; round < ROUNDS; round += 1) {
      const panel = await open(page);
      await take(page);
      wire().length = 0;
      const button = panel.getByRole("button", { name: "Choose files" });
      const wait = () =>
        page.waitForEvent("filechooser", { timeout: 3000 }).then(() => true, () => false);
      let waiting: Promise<boolean>;
      if (order === "new") {
        waiting = wait();
        await button.focus();
      } else {
        await button.focus();
        waiting = wait();
      }
      await page.keyboard.press("Enter");
      const came = await waiting;
      const log = [...wire()];
      const known = log.find((l) => l[1] === "answered" && l[3] === "true")?.[0] ?? Infinity;
      const down = log.find((l) => l[1] === "sent" && l[2] === "dispatchKeyEvent")?.[0] ?? 0;
      const up = log.findLast((l) => l[1] === "answered" && l[2] === "dispatchKeyEvent")?.[0] ?? 0;
      gaps.push(known - down);
      if (known > up) late += 1;
      if (!came) {
        missed += 1;
        if (missed <= 2) {
          const zero = log[0]?.[0] ?? 0;
          console.log(
            `MISSED ${order} round ${round}\n  wire ${JSON.stringify(log.map((l) => [Math.round((l[0] - zero) * 100) / 100, ...l.slice(1)]))}\n  page ${JSON.stringify(await take(page))}`,
          );
        }
      }
      await close(page);
    }
    gaps.sort((a, b) => a - b);
    console.log(
      `RESULT wire-${order}: ${missed} of ${ROUNDS} missed; the browser knew it after the key up: ${late}; known minus key down in ms: median ${gaps[ROUNDS / 2]?.toFixed(2)}, max ${gaps.at(-1)?.toFixed(2)}`,
    );
  });
}

// What a choice leaves in the page when nobody told the browser to give it to the test.
test("TEST-unheard", { tag: "@pr" }, async ({ page }) => {
  await watch(page);
  await new UploadService().start(page);
  await openDocuments(page);
  const panel = await open(page);
  await panel.getByRole("button", { name: "Choose files" }).focus();
  await take(page);
  await page.keyboard.press("Enter");
  await page.waitForTimeout(1500);
  console.log(`UNHEARD page ${JSON.stringify(await take(page))}`);
});

// A person: the browser always gives the choice to the test, so only the page can lose a press. The button gets
// the focus in the moment in which it is in the page, and the key comes at once.
for (const way of ["Enter", "Space", "virtual"] as const) {
  test(`TEST-person-${way}`, { tag: "@pr" }, async ({ page, browserName }) => {
    test.setTimeout(600_000);
    await watch(page);
    let choices = 0;
    await new UploadService().start(page);
    await openDocuments(page);
    // After the page is there: a new page can have a new process, and Firefox forgets the message then.
    page.on("filechooser", () => {
      choices += 1;
    });
    await take(page);
    if (browserName === "chromium") {
      const session = await page.context().newCDPSession(page);
      await session.send("Emulation.setCPUThrottlingRate", { rate: 4 });
    }
    const count: Record<string, number> = {};
    for (let round = 0; round < ROUNDS; round += 1) {
      await page.getByRole("button", { name: "Upload documents" }).focus();
      await take(page);
      const before = choices;
      const ready = page.evaluate(
        (isVirtual) =>
          new Promise<void>((resolve) => {
            const look = () => {
              const button = [...document.querySelectorAll("button")].find(
                (each) => each.textContent === "Choose files",
              );
              if (button === undefined) return false;
              button.focus();
              if (isVirtual) button.click();
              resolve();
              return true;
            };
            if (look()) return;
            const seen = new MutationObserver(() => {
              if (look()) seen.disconnect();
            });
            seen.observe(document.body, { childList: true, subtree: true });
          }),
        way === "virtual",
      );
      await page.keyboard.press("Enter");
      await ready;
      if (way !== "virtual") await page.keyboard.press(way);
      await page.waitForTimeout(150);
      const trail = await take(page);
      const last = trail.findLast((note) => note[1] === "keyup");
      const onButton = way === "virtual" || String(last?.[3]).startsWith("BUTTON:Choose files");
      const asked = trail.some((note) => note[1] === "click" && String(note[3]).startsWith("INPUT"));
      const end = `${onButton ? "press on the button" : "press elsewhere"}, ${asked ? "the page asked" : "the page did not ask"}, ${choices > before ? "a choice came" : "no choice"}`;
      count[end] = (count[end] ?? 0) + 1;
      if (onButton && !(asked && choices > before) && count[end] <= 2) {
        console.log(`LOST ${way} round ${round} ${JSON.stringify(trail)}`);
      }
      await page.keyboard.press("Escape");
      await expect(page.getByRole("complementary")).toHaveCount(0);
    }
    console.log(`RESULT person-${way}: ${JSON.stringify(count)}`);
  });
}

// Escape after a press on the button, while the panel can still fade in.
for (const how of ["choice", "plain"] as const) {
  test(`TEST-escape-${how}`, { tag: "@pr" }, async ({ page }) => {
    test.setTimeout(600_000);
    await watch(page);
    await new UploadService().start(page);
    await openDocuments(page);
    page.on("filechooser", () => undefined);
    let stuck = 0;
    for (let round = 0; round < ROUNDS; round += 1) {
      await take(page);
      const panel = await open(page);
      if (how === "choice") {
        await panel.getByRole("button", { name: "Choose files" }).focus();
        await page.keyboard.press("Enter");
      }
      await page.keyboard.press("Escape");
      const gone = await expect(panel).toHaveCount(0, { timeout: 3000 }).then(() => true, () => false);
      if (gone) continue;
      stuck += 1;
      const state = await page.evaluate(() => {
        const place = document.querySelector("section[role=complementary]")?.parentElement?.parentElement;
        return JSON.stringify({
          attributes: place?.getAttributeNames().filter((name) => name.startsWith("data-")),
          opacity: place && getComputedStyle(place).opacity,
          animations: place?.getAnimations().map((a) => [a.playState, String(a.currentTime), a.pending]),
          active: document.activeElement?.tagName + ":" + document.activeElement?.textContent?.slice(0, 20),
          visible: document.visibilityState,
          hasFocus: document.hasFocus(),
        });
      });
      const trail = JSON.stringify(await take(page));
      await page.keyboard.press("Escape");
      const second = await expect(panel).toHaveCount(0, { timeout: 3000 }).then(() => true, () => false);
      if (stuck <= 3) console.log(`STUCK ${how} round ${round} ${state} second Escape closes: ${second}\n  ${trail}`);
      if (!second) {
        await page.reload();
        await openDocuments(page);
      }
    }
    console.log(`RESULT escape-${how}: ${stuck} of ${ROUNDS} stuck`);
  });
}
