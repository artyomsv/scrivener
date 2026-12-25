import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";

// P32. The listeners make a test red if the browser or the router writes the path to the console.

const TAGS = { tag: ["@pr", "@NFR-65", "@NFR-67"] };
const HEADING = {
  en: "This page does not exist.",
  de: "Diese Seite gibt es nicht.",
};

test("T-REF-01 page not found beside the reference", TAGS, async ({ page }) => {
  await page.goto("/TEST-unknown");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(HEADING.en);
  expect(await compareWithReference(page, "p32", "ready")).toEqual([
    "reference-p32-ready-desktop-light.png",
    "reference-p32-ready-desktop-dark.png",
    "reference-p32-ready-phone-light.png",
  ]);
});

// "%E0%A4" is a broken letter: nobody can decode this path.
for (const path of [
  "/CANARY-path?text=CANARY-query#CANARY-part",
  "/documents/CANARY-name",
  "/CANARY-path%E0%A4",
]) {
  test(
    `T-UIX-04 only the address has the path ${path}`,
    TAGS,
    async ({ page }) => {
      const calls: string[] = [];
      page.on("request", (request) => {
        if (!request.isNavigationRequest()) calls.push(request.url());
      });
      await page.goto(path);
      await expect(page.getByRole("heading", { level: 1 })).toHaveText(
        HEADING.en,
      );
      await expect(page).toHaveTitle(/^Page not found - \S+$/);
      const kept = await page.evaluate(() =>
        JSON.stringify([
          document.documentElement.outerHTML,
          history.state,
          { ...localStorage },
          { ...sessionStorage },
        ]),
      );
      expect(kept).not.toContain("CANARY");
      expect(calls.join("\n")).not.toContain("CANARY");
      expect(calls.join("\n")).not.toContain("/api/");
    },
  );
}

for (const theme of ["light", "dark"] as const) {
  for (const locale of ["en-GB", "de-CH"]) {
    test.describe(() => {
      test.use({
        locale,
        colorScheme: theme,
        viewport: { width: 320, height: 568 },
        // See startPageAxe.spec.ts.
        trace: "off",
      });

      test(
        `T-A11-01, T-A11-03 page not found at 320 px: ${theme} ${locale}`,
        TAGS,
        async ({ page }) => {
          await page.goto("/TEST-unknown");
          const heading = page.getByRole("heading", { level: 1 });
          await expect(heading).toHaveText(
            locale === "de-CH" ? HEADING.de : HEADING.en,
          );
          const tooWide = await page.evaluate(() => {
            const { scrollWidth, clientWidth } = document.documentElement;
            return scrollWidth - clientWidth;
          });
          expect(tooWide).toBe(0);
          expect(await axeFaults(page)).toEqual([]);
        },
      );
    });
  }
}

test(
  "the keyboard opens the home page and comes back",
  TAGS,
  async ({ page }) => {
    await page.goto("/TEST-unknown");
    const heading = page.getByRole("heading", { level: 1 });
    await expect(heading).toBeFocused();
    await page.keyboard.press("Tab");
    await expect(page.getByRole("link", { name: "Home" })).toBeFocused();
    await page.keyboard.press("Tab");
    await expect(page.getByRole("link", { name: "Documents" })).toBeFocused();
    await page.keyboard.press("Enter");
    // Nobody is logged in.
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(page).toHaveTitle(/^Welcome - /);
    await expect(heading).toBeFocused();
    await page.goBack();
    await expect(heading).toHaveText(HEADING.en);
  },
);
