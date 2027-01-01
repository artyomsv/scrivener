import type { Page } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

// What a test with two tabs must know: what a tab was told, and if its content was ever gone.

interface Watched {
  messages: string[];
  /** The heading of the page at the start of the watch. */
  heading: Element;
  /** When this heading was gone, by the clock of the computer. */
  emptyAt?: number;
}

declare global {
  interface Window {
    TEST_watched?: Watched;
  }
}

/** Starts again with each call. */
export async function watchTab(tab: Page): Promise<void> {
  const found = tab.getByRole("heading", { level: 1, includeHidden: true });
  await found.evaluate((heading) => {
    const watched: Watched = { messages: [], heading };
    window.TEST_watched = watched;
    new BroadcastChannel("docvault").onmessage = ({
      data,
    }: MessageEvent<{ type: string }>) => {
      watched.messages.push(data.type);
    };
    const look = new MutationObserver(() => {
      if (heading.isConnected) return;
      look.disconnect();
      watched.emptyAt = Date.now();
    });
    look.observe(document, { childList: true, subtree: true });
  });
}

/**
 * All that this tab was told until now. The last message comes from the other tab too, so nothing of it can still
 * be on its way. The app does not know this message and ignores it.
 */
export async function toldUntilNow(tab: Page, other: Page): Promise<string[]> {
  const read = () =>
    tab.evaluate(() => window.TEST_watched?.messages ?? ["nobody watches"]);
  await other.evaluate(() => {
    const channel = new BroadcastChannel("docvault");
    channel.postMessage({ type: "TEST-last" });
    channel.close();
  });
  await expect.poll(read).toContain("TEST-last");
  return (await read()).filter((type) => type !== "TEST-last");
}

/** The same heading as at the start: the page was never empty, so an input is still there too. */
export function isSameContent(tab: Page): Promise<boolean> {
  return tab.evaluate(() => window.TEST_watched?.heading.isConnected === true);
}

/** When the content of the page was gone. */
export async function emptyAt(tab: Page): Promise<number> {
  const read = () => tab.evaluate(() => window.TEST_watched?.emptyAt ?? 0);
  await expect.poll(read).toBeGreaterThan(0);
  return read();
}
