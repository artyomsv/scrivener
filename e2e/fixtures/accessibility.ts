import type { Page } from "@playwright/test";
import { type PageId, PAGES } from "../pages.ts";
import { axeFaults } from "./axe.ts";
import { keyboardFaults } from "./keyboard.ts";

// T-A11-01, T-A11-03 and T-A11-05 for the page as it is open now (part 10, section 14.2). A test opens
// each state of its page in both languages. It needs "trace: off", see startPageAxe.spec.ts.

/** The smallest phone of part 08. A window of 1280 px at 400% zoom has the same width. */
const SMALLEST = { width: 320, height: 568 };

/** WCAG 1.4.12. Without "hyphens", because a browser can have no word list for the language. */
const SPACING = `
  * { hyphens: manual !important; }
  * { line-height: 1.5 !important; letter-spacing: 0.12em !important; word-spacing: 0.16em !important; }
  p { margin-bottom: 2em !important; }`;

/** The app measures some parts after a change, so wait for two pictures. */
function settle(page: Page) {
  return page.evaluate(async () => {
    await document.fonts.ready;
    for (let count = 0; count < 2; count += 1) {
      await new Promise((resolve) => {
        requestAnimationFrame(resolve);
      });
    }
  });
}

async function faultsOfAxe(page: Page): Promise<string[]> {
  const faults: string[] = [];
  for (const theme of ["dark", "light"] as const) {
    await page.emulateMedia({ colorScheme: theme });
    const shown = await page.evaluate(
      () => getComputedStyle(document.documentElement).colorScheme,
    );
    // A theme that the person chose wins over the one of the system.
    if (shown !== theme) {
      throw new Error(`The page shows the theme "${shown}" and not "${theme}"`);
    }
    faults.push(...(await axeFaults(page)).map((each) => `${theme}: ${each}`));
  }
  return faults;
}

/** A page that scrolls to the side, and words that a part or the window cuts. */
function roomFaults(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    /** Null: nobody sees the words, or a person can scroll to them. */
    function isCut(node: Node): boolean | null {
      const range = document.createRange();
      range.selectNodeContents(node);
      const words = range.getBoundingClientRect();
      if (words.width === 0) return null;
      let cut =
        words.left < -1 ||
        words.right > document.documentElement.clientWidth + 1;
      let part = node.parentElement;
      if (part?.checkVisibility({ visibilityProperty: true }) !== true) {
        return null;
      }
      // The font has some room above and below its letters.
      const room = Number.parseFloat(getComputedStyle(part).fontSize) * 0.2;
      for (
        ;
        part !== null && part !== document.body;
        part = part.parentElement
      ) {
        const { clipPath, overflowX, overflowY } = getComputedStyle(part);
        const isHidden = clipPath !== "none" || part.clientWidth === 1;
        if (isHidden || /auto|scroll/.test(overflowX)) return null;
        const box = part.getBoundingClientRect();
        if (/hidden|clip/.test(overflowX)) {
          cut ||= words.left < box.left - 1 || words.right > box.right + 1;
        }
        if (/hidden|clip/.test(overflowY)) {
          cut ||=
            words.top < box.top - room || words.bottom > box.bottom + room;
        }
      }
      return cut;
    }

    const faults: string[] = [];
    const { scrollWidth, clientWidth } = document.documentElement;
    if (scrollWidth > clientWidth) {
      faults.push(
        `the page is ${String(scrollWidth - clientWidth)} px too wide`,
      );
    }
    const walker = document.createTreeWalker(
      document.body,
      NodeFilter.SHOW_TEXT,
    );
    while (walker.nextNode() !== null) {
      const words = walker.currentNode.textContent?.trim() ?? "";
      if (words !== "" && isCut(walker.currentNode) === true) {
        faults.push(`cut: "${words.slice(0, 60)}"`);
      }
    }
    return faults;
  });
}

async function spacingFaults(page: Page): Promise<string[]> {
  // A style element would be against the CSP of the page.
  await page.evaluate((text) => {
    const sheet = new CSSStyleSheet();
    sheet.replaceSync(text);
    document.adoptedStyleSheets.push(sheet);
  }, SPACING);
  await settle(page);
  const isWider = await page.evaluate(() => {
    const { letterSpacing, fontSize } = getComputedStyle(document.body);
    return Number.parseFloat(letterSpacing) > Number.parseFloat(fontSize) / 10;
  });
  if (!isWider) throw new Error("The text spacing did not reach the page");
  const faults = await roomFaults(page);
  // TRIAL
  for (const hyphens of ["auto", "manual"]) {
    for (const wrap of ["normal", "break-word"]) {
      const wide = await page.evaluate(
        ([one, two]) => {
          const sheet = new CSSStyleSheet();
          sheet.replaceSync(
            `* { hyphens: ${one} !important; overflow-wrap: ${two} !important; }`,
          );
          document.adoptedStyleSheets.push(sheet);
          const { scrollWidth, clientWidth, lang } = document.documentElement;
          document.adoptedStyleSheets.pop();
          return `${lang}: ${String(scrollWidth - clientWidth)} px`;
        },
        [hyphens, wrap] as const,
      );
      console.log(`PROBE wide hyphens=${hyphens} wrap=${wrap} ${wide}`);
    }
  }
  console.log(`PROBE spacing faults ${JSON.stringify(faults)}`);
  await page.evaluate(() => {
    document.adoptedStyleSheets.pop();
  });
  await settle(page);
  return faults;
}

/** With reduced motion a change takes no time. 10 ms is no movement. */
function motionFaults(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const isLong = (times: string) =>
      times.split(",").some((time) => Number.parseFloat(time) > 0.01);
    const faults: string[] = [];
    const walker = document.createTreeWalker(
      document.documentElement,
      NodeFilter.SHOW_ELEMENT,
    );
    do {
      const element = walker.currentNode as Element;
      const style = getComputedStyle(element);
      const isMoving =
        isLong(style.transitionDuration) ||
        (style.animationName !== "none" && isLong(style.animationDuration)) ||
        style.scrollBehavior === "smooth";
      if (isMoving) {
        const words = element.textContent.trim().slice(0, 60);
        faults.push(`${element.localName} "${words}" moves`);
      }
    } while (walker.nextNode() !== null);
    return faults;
  });
}

/**
 * Forced colours take away grounds and shadows, so the focus needs an outline. The Chromium of CI knows
 * the setting but does not replace the colours: a person must look at them (docs/UNVERIFIED.md).
 */
async function forcedColourFaults(page: Page): Promise<string[]> {
  await page.emulateMedia({ forcedColors: "active" });
  await settle(page);
  const isForced = await page.evaluate(
    () => matchMedia("(forced-colors: active)").matches,
  );
  if (!isForced) throw new Error("The browser does not force the colours");
  const faults = [...(await roomFaults(page)), ...(await keyboardFaults(page))];
  await page.emulateMedia({ forcedColors: "none" });
  return faults;
}

/** All faults of the open page at 320 px. The page keeps this size, the light theme and no motion. */
export async function accessibilityFaults(page: Page): Promise<string[]> {
  await page.setViewportSize(SMALLEST);
  await page.emulateMedia({ reducedMotion: "reduce", colorScheme: "light" });
  await settle(page);
  const checks = {
    axe: faultsOfAxe,
    "320 px": roomFaults,
    "reduced motion": motionFaults,
    keyboard: keyboardFaults,
    "text spacing": spacingFaults,
    "forced colours": forcedColourFaults,
  };
  const faults: string[] = [];
  for (const [name, check] of Object.entries(checks)) {
    faults.push(...(await check(page)).map((fault) => `${name}: ${fault}`));
  }
  return faults;
}

/** The same for a page of the list in pages.ts. */
export async function pageFaults(page: Page, id: PageId): Promise<string[]> {
  const { pathname } = new URL(page.url());
  if (!PAGES[id].path.test(pathname)) {
    throw new Error(`The open page is not ${id}`);
  }
  return accessibilityFaults(page);
}
