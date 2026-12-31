import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, type Page } from "@playwright/test";
import { takePicture } from "./picture.ts";

// T-REF-01: the reference design on the left, the built page on the right (part 10, section 14.3).
// A person compares them. A difference makes no test red.

interface Picture {
  file: string;
  device: string;
  theme: "light" | "dark";
  width: number;
  height: number;
}

interface State {
  state: string;
  pictures: Picture[];
}

interface Index {
  pages: { id: string; states: State[] }[];
  dialogs: { id: string; pictures: Picture[] }[];
}

const ROOT = path.join(import.meta.dirname, "../..");
const REFERENCE = "design/reference";
const PICTURES = "e2e/test-results/pictures";

/** The one state of a dialog, as in the names of its files. */
const DIALOG = "dialog";

function statesOf(id: string): State[] {
  const { pages, dialogs } = JSON.parse(
    readFileSync(path.join(ROOT, REFERENCE, "index.json"), "utf8"),
  ) as Index;
  const page = pages.find((entry) => entry.id === id);
  if (page !== undefined) return page.states;
  const dialog = dialogs.find((entry) => entry.id === id);
  if (dialog !== undefined) {
    return [{ state: DIALOG, pictures: dialog.pictures }];
  }
  throw new Error(`${REFERENCE}/index.json has no page or dialog "${id}".`);
}

/** The pictures of the reference with their device, theme and size. */
export function referencePictures(id: string, state: string): Picture[] {
  const states = statesOf(id);
  const found = states.find((entry) => entry.state === state);
  if (found === undefined) {
    const known = states.map((entry) => entry.state).join(", ");
    throw new Error(
      `${REFERENCE}/index.json has no state "${state}" of "${id}". It has: ${known}.`,
    );
  }
  return found.pictures;
}

/** One sheet with a title and both pictures in their real size. */
export function sheetOf(title: string, reference: string, built: string) {
  const side = (name: string, picture: string) =>
    `<figure style="margin:0"><figcaption>${name}: ${title}</figcaption><img alt="" style="display:block" src="${picture}"></figure>`;
  return `<body style="margin:0;display:flex;align-items:start;gap:16px;background:#808080;font:16px/32px sans-serif">${side("Reference", reference)}${side("Built page", built)}`;
}

function dataAddress(type: string, picture: Buffer): string {
  return `data:image/${type};base64,${picture.toString("base64")}`;
}

/**
 * After a new window size the page can still have the old one for a moment, and its height can still change.
 * Then a dialog stood 28 px too low in the picture, or a page had empty space at its end.
 */
async function resizeTo(page: Page, width: number, height: number) {
  await page.setViewportSize({ width, height });
  const sizes: string[] = [];
  await expect
    .poll(
      async () => {
        const [size, room] = await page.evaluate(() => {
          const { scrollWidth, scrollHeight } = document.documentElement;
          return [
            [window.innerWidth, window.innerHeight].join(),
            [scrollWidth, scrollHeight].join(),
          ] as const;
        });
        sizes.push(size === [width, height].join() ? room : "old window");
        const last = sizes.slice(-3);
        return last.length === 3 && last.every((each) => each === room);
      },
      { intervals: [50], message: "the page rests in its new window" },
    )
    .toBe(true);
}

/**
 * A bar that sticks to the lower edge of the window lies over the content of a longer page. Only in a
 * window as high as the page does it stand at its own place.
 */
export async function showWholePage(page: Page): Promise<void> {
  const { width, height } = await page.evaluate(() => ({
    width: window.innerWidth,
    height: Math.max(window.innerHeight, document.documentElement.scrollHeight),
  }));
  await resizeTo(page, width, height);
}

/** A theme that the person chose wins over the one of the system. Then the picture would lie. */
async function showIn(page: Page, { theme, width, height }: Picture) {
  // Without motion, as in the reference.
  await page.emulateMedia({ colorScheme: theme, reducedMotion: "reduce" });
  const shown = await page.evaluate(async () => {
    await document.fonts.ready;
    return getComputedStyle(document.documentElement).colorScheme;
  });
  if (shown !== theme) {
    throw new Error(`The page shows the theme "${shown}" and not "${theme}".`);
  }
  await resizeTo(page, width, height);
}

/** A new tab, so the built page stays open. */
async function saveSheet(page: Page, html: string, width: number, to: string) {
  const sheet = await page.context().newPage();
  await sheet.setViewportSize({ width, height: 100 });
  await sheet.setContent(html);
  // Fails for a picture that the browser cannot read. Else its place stays empty.
  await sheet.evaluate(async () => {
    await Promise.all([...document.images].map((image) => image.decode()));
  });
  await takePicture(sheet, { path: to, fullPage: true });
  await sheet.close();
}

/**
 * Shows the open page or dialog in each size and theme that the reference has for this state, and
 * makes one picture for each. The state of a dialog is "dialog". Gives the names of the files in
 * e2e/test-results/pictures. The page keeps the last size and theme.
 *
 * A state that the reference does not have stands beside the nearest one. "shown" is then its name.
 */
export async function compareWithReference(
  page: Page,
  id: string,
  state: string,
  shown = state,
): Promise<string[]> {
  const names: string[] = [];
  for (const picture of referencePictures(id, state)) {
    const { file, device, theme, width } = picture;
    await showIn(page, picture);
    if (state !== DIALOG) await showWholePage(page);
    // The reference shows a dialog in one window, and a page in its full height.
    const built = await takePicture(page, {
      fullPage: state !== DIALOG,
      animations: "disabled",
      scale: "css",
    });
    const reference = readFileSync(path.join(ROOT, REFERENCE, file));
    const name = `reference-${id}-${shown}-${device}-${theme}.png`;
    await saveSheet(
      page,
      sheetOf(
        `${id}, ${shown}, ${device}, ${theme}`,
        dataAddress("jpeg", reference),
        dataAddress("png", built),
      ),
      2 * width + 16,
      path.join(ROOT, PICTURES, name),
    );
    names.push(name);
  }
  return names;
}
