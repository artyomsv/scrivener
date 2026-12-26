import type { Locator } from "@playwright/test";

/** From the smallest phone over the narrow left columns up to the last width before the wide one. */
export const COLUMN_WIDTHS = [320, 700, 1000, 1199] as const;
/** In percent. 200 is in part 08, section 19. */
export const TEXT_SIZES = [100, 200] as const;

/**
 * The words that stand outside of the column around this part, with their distance in px. The page itself is not too wide
 * then, so nobody sees it there. Without "hyphens", because a browser can have no word list for the language.
 */
export function wordsOutside(
  part: Locator,
  textSize: (typeof TEXT_SIZES)[number],
): Promise<string[]> {
  return part.evaluate(async (element, size) => {
    const box = element.parentElement;
    if (box === null) throw new Error("The part stands in no column");
    const root = document.documentElement;
    root.style.fontSize = `${String(size)}%`;
    root.style.hyphens = "manual";
    await document.fonts.ready;
    const { left, right } = box.getBoundingClientRect();
    const style = getComputedStyle(box);
    const start = left + Number.parseFloat(style.paddingLeft);
    const end = right - Number.parseFloat(style.paddingRight);

    /** Only a screen reader gets the words, or nobody. */
    function isHidden(inner: Element | null): boolean {
      if (inner === null || inner === box) return false;
      return (
        getComputedStyle(inner).clipPath !== "none" ||
        !inner.checkVisibility({ visibilityProperty: true }) ||
        isHidden(inner.parentElement)
      );
    }

    const found: string[] = [];
    let count = 0;
    const walker = document.createTreeWalker(box, NodeFilter.SHOW_TEXT);
    while (walker.nextNode() !== null) {
      const node = walker.currentNode;
      const range = document.createRange();
      range.selectNodeContents(node);
      const words = range.getBoundingClientRect();
      if (words.width === 0 || isHidden(node.parentElement)) continue;
      count += 1;
      const over = Math.ceil(Math.max(words.right - end, start - words.left));
      if (over > 1) {
        found.push(`${node.textContent ?? ""}: ${String(over)} px`);
      }
    }
    if (count === 0) throw new Error("The column shows no words");
    return found;
  }, textSize);
}
