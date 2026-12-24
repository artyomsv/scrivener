import AxeBuilder from "@axe-core/playwright";
import type { Page } from "@playwright/test";

// The rules of WCAG 2.0 and 2.1, levels A and AA (part 10, T-A11-01).
const TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"];

/** Each fault that axe finds on the page as it is now: the rule and the element. */
export async function axeFaults(page: Page): Promise<string[]> {
  const { violations } = await new AxeBuilder({ page })
    .withTags(TAGS)
    .analyze();
  return violations.flatMap(({ id, nodes }) =>
    nodes.map(({ target }) => `${id}: ${JSON.stringify(target)}`),
  );
}
