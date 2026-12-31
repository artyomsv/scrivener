import type { Page } from "@playwright/test";

/** Words that the window cuts, or a page that scrolls to the side. */
export function isTooWide(page: Page): Promise<boolean> {
  return page.evaluate(
    () =>
      document.documentElement.scrollWidth >
      document.documentElement.clientWidth,
  );
}
