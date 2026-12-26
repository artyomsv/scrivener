import type { JSHandle, Page } from "@playwright/test";

// The functions inside "evaluate" run in the browser, so they cannot use another function of this file.

/** Each control that the Tab key must reach, in the order of the page. */
function findStops(): Element[] {
  function isOff(element: Element): boolean {
    for (let each: Element | null = element; each; each = each.parentElement) {
      if (each.hasAttribute("inert")) return true;
      // While a form is saved, only its fieldset is off.
      if (each instanceof HTMLFieldSetElement && each.disabled) return true;
    }
    return (element as HTMLButtonElement).disabled;
  }
  const stops: Element[] = [];
  const walker = document.createTreeWalker(
    document.body,
    NodeFilter.SHOW_ELEMENT,
  );
  while (walker.nextNode() !== null) {
    const element = walker.currentNode;
    if (!(element instanceof HTMLElement) || element.tabIndex < 0) continue;
    if (element instanceof HTMLAnchorElement && element.href === "") continue;
    // The Tab key goes to one radio button of a group, and the arrow keys to the others.
    if (
      element instanceof HTMLInputElement &&
      element.type === "radio" &&
      !element.checked
    ) {
      continue;
    }
    if (isOff(element)) continue;
    if (element.checkVisibility({ visibilityProperty: true })) {
      stops.push(element);
    }
  }
  return stops;
}

interface Stop {
  index: number;
  name: string;
  hasRing: boolean;
  isInView: boolean;
}

/** The control with the focus. Null: the focus left the page. */
function readFocus(stops: Element[]): Stop | null {
  const element = document.activeElement;
  if (element === null || element === document.body) return null;
  // For example a part that scrolls. The browser makes it a stop by itself.
  if (!stops.includes(element)) stops.push(element);

  // A checkbox of the system is hidden, and a drawing in its label shows the state.
  let label = element;
  while (label.localName !== "label" && label.parentElement !== null) {
    label = label.parentElement;
  }
  const isInLabel = label.localName === "label";
  const shown = isInLabel ? label : element;
  const parts = [element];
  if (isInLabel) {
    const walker = document.createTreeWalker(label, NodeFilter.SHOW_ELEMENT);
    parts.push(label);
    while (walker.nextNode() !== null) {
      parts.push(walker.currentNode as Element);
    }
  }
  const hasRing = parts.some((part) => {
    const { outlineStyle, outlineWidth, outlineColor } = getComputedStyle(part);
    return (
      outlineStyle !== "none" &&
      Number.parseFloat(outlineWidth) >= 2 &&
      outlineColor !== "rgba(0, 0, 0, 0)"
    );
  });
  const box = shown.getBoundingClientRect();
  return {
    index: stops.indexOf(element),
    name:
      element.getAttribute("aria-label") ??
      (shown.textContent.trim().slice(0, 60) || element.localName),
    hasRing,
    isInView:
      box.width > 1 &&
      box.height > 1 &&
      box.right > 0 &&
      box.bottom > 0 &&
      box.left < window.innerWidth &&
      box.top < window.innerHeight,
  };
}

/** TRIAL: the same stop now, after 2 pictures and after 100 and 400 ms of the real time. */
async function look(page: Page, stops: JSHandle<Element[]>, why: string) {
  for (const pause of [0, 20, 100, 400]) {
    await new Promise((resolve) => setTimeout(resolve, pause));
    const stop = await stops.evaluate(readFocus);
    const facts = await page.evaluate(() => {
      const box = document.activeElement?.getBoundingClientRect();
      return {
        hasFocus: document.hasFocus(),
        top: Math.round(box?.top ?? -1),
        height: Math.round(box?.height ?? -1),
        inner: innerHeight,
        scrollY: Math.round(scrollY),
        forced: matchMedia("(forced-colors: active)").matches,
      };
    });
    console.log(
      `PROBE ${why} +${String(pause)}: ${stop?.name ?? "null"} seen=${String(stop?.isInView)} ${JSON.stringify(facts)}`,
    );
  }
}

/** The next Tab goes to the first control of the page. */
async function goToStart(page: Page) {
  await page.evaluate(() => {
    document.body.tabIndex = -1;
    document.body.focus();
    document.body.removeAttribute("tabindex");
    window.scrollTo(0, 0);
  });
}

async function walk(page: Page, stops: JSHandle<Element[]>): Promise<string[]> {
  const names = await stops.evaluate((elements) =>
    elements.map(
      (element) =>
        element.getAttribute("aria-label") ??
        (element.textContent.trim().slice(0, 60) || element.localName),
    ),
  );
  if (names.length === 0) throw new Error("The page has no control.");
  const faults: string[] = [];
  const seen = new Set<number>();
  await goToStart(page);
  for (let last = -1; ;) {
    await page.keyboard.press("Tab");
    const stop = await stops.evaluate(readFocus);
    if (stop?.index === last) {
      await look(page, stops, "stays");
      await page.keyboard.press("Tab");
      await look(page, stops, "stays, one Tab more");
    }
    if (stop === null || seen.has(stop.index)) break;
    seen.add(stop.index);
    last = stop.index;
    if (!stop.hasRing) faults.push(`no focus ring on "${stop.name}"`);
    if (!stop.isInView) await look(page, stops, "unseen");
  }
  const missed = names.filter((_, index) => !seen.has(index));
  return [...faults, ...missed.map((name) => `Tab does not reach "${name}"`)];
}

/** Goes over the page with the Tab key: each control is reached, is in the window and has a focus ring. */
export async function keyboardFaults(page: Page): Promise<string[]> {
  const stops = await page.evaluateHandle(findStops);
  try {
    return await walk(page, stops);
  } finally {
    await stops.dispose();
  }
}
