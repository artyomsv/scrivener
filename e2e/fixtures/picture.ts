import type { Page, PageScreenshotOptions } from "@playwright/test";

const inPicture = new WeakSet<Page>();

/** For the listeners: a test takes a picture of this page now. */
export function isInPicture(page: Page): boolean {
  return inPicture.has(page);
}

/** Messages of a page arrive in their order, so after this answer all older ones are here. */
export async function waitForMessages(page: Page): Promise<void> {
  // A page that is closed or on its way to another one has no answer.
  await page.evaluate(() => null).catch(() => null);
}

/** WebKit tells the page about a refused style in a later task, so the event can come after the picture. */
async function waitForEvents(page: Page): Promise<void> {
  await page
    .evaluate(() => new Promise((resolve) => setTimeout(resolve, 50)))
    .catch(() => null);
}

/** A picture of a page of the app. Without this function it is a finding in WebKit, see knownLines.ts. */
export async function takePicture(
  page: Page,
  options: PageScreenshotOptions,
): Promise<Buffer> {
  await waitForMessages(page);
  inPicture.add(page);
  try {
    return await page.screenshot(options);
  } finally {
    await waitForEvents(page);
    await waitForMessages(page);
    inPicture.delete(page);
  }
}
