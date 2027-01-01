import type { Page } from "@playwright/test";
import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";

// Each check of fixtures/accessibility.ts finds a planted fault.

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

/** On a page without a fault, see pageNotFoundAxe.spec.ts. */
async function plant(page: Page) {
  await page.evaluate(() => {
    const add = (name: string, text: string) => {
      const element = document.createElement(name);
      element.textContent = text;
      document.body.append(element);
      return element;
    };
    add("button", "");
    add("p", "TEST wide").style.width = "400px";
    const tight = add("div", "TEST words in a tight box");
    tight.style.cssText =
      "width: max-content; white-space: nowrap; overflow: hidden";
    tight.style.width = `${String(Math.ceil(tight.getBoundingClientRect().width))}px`;
    const long = "TESTLONG".repeat(8);
    add("p", `${long} breaks`);
    add("p", `${long} stays`).style.overflowWrap = "normal";
    add("p", "TEST motion").style.transition = "opacity 1s";
    add("button", "TEST far away").style.cssText =
      "position: fixed; left: -999px";
    add("button", "TEST no ring").style.outline = "none";
    add("video", "").setAttribute("aria-label", "TEST video without buttons");
    const trap = add("button", "TEST trap");
    trap.addEventListener("keydown", (event) => {
      event.preventDefault();
    });
    add("button", "TEST behind the trap");
  });
}

test(
  "T-A11-01, T-A11-03 and T-A11-05 find planted faults",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await page.goto("/TEST-unknown");
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await plant(page);
    const faults = await pageFaults(page, "P32");
    for (const fault of [
      /^axe: light: button-name: /,
      /^axe: dark: button-name: /,
      /^320 px: the page is \d+ px too wide$/,
      /^reduced motion: p "TEST motion" moves$/,
      /^keyboard: no focus ring on "TEST no ring"$/,
      /^keyboard: "TEST far away" has the focus unseen$/,
      /^keyboard: the focus stays on "TEST trap"$/,
      /^keyboard: Tab does not reach "TEST behind the trap"$/,
      /^text spacing: cut: "TEST words in a tight box"$/,
      /^forced colours: no focus ring on "TEST no ring"$/,
    ]) {
      expect(faults).toContainEqual(expect.stringMatching(fault));
    }
    // Nobody can do anything with it, so it is no fault that the Tab key does not go there.
    expect(faults.join()).not.toContain("TEST video without buttons");
    const cut = faults.filter((fault) => fault.includes("TESTLONG"));
    // The words of a fault end after 60 characters, so count: only the planted one, in 3 checks.
    expect(cut).toHaveLength(3);
    // It fits without the wider spacing.
    expect(faults).not.toContain('320 px: cut: "TEST words in a tight box"');
    await expect(pageFaults(page, "P01")).rejects.toThrow("is not P01");
  },
);
