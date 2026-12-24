import AxeBuilder from "@axe-core/playwright";
import type { Page } from "@playwright/test";

// The rules of WCAG 2.0 and 2.1, levels A and AA.
const TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"];

/** Each fault that axe finds on the page as it is now: the rule and the element. */
export async function axeFaults(page: Page): Promise<string[]> {
  const { passes, violations } = await new AxeBuilder({ page })
    .withTags(TAGS)
    .analyze();
  // Else a page without any text, or a rule that is off, looks like a good one.
  if (!passes.some(({ id }) => id === "color-contrast")) {
    throw new Error("axe did not look at the contrast of a text");
  }
  return violations.flatMap(({ id, nodes }) =>
    nodes.map(({ target }) => `${id}: ${JSON.stringify(target)}`),
  );
}
