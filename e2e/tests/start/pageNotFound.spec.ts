import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";

// P32. The listeners make a test red if the browser or the router writes the path to the console.

const TAGS = { tag: ["@pr", "@NFR-65"] };
const HEADING = "This page does not exist.";

test("T-REF-01 page not found beside the reference", TAGS, async ({ page }) => {
  await page.goto("/TEST-unknown");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(HEADING);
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
  test(`only the address has the path ${path}`, TAGS, async ({ page }) => {
    const calls: string[] = [];
    page.on("request", (request) => {
      if (!request.isNavigationRequest()) calls.push(request.url());
    });
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(HEADING);
    await expect(page).toHaveTitle(/^Page not found - \S+$/);
    const kept = await page.evaluate(() =>
      JSON.stringify([
        document.documentElement.outerHTML,
        history.state,
        Object.entries(localStorage),
        Object.entries(sessionStorage),
      ]),
    );
    expect(kept).not.toContain("CANARY");
    expect(calls.join("\n")).not.toContain("CANARY");
    expect(calls.join("\n")).not.toContain("/api/");
  });
}

test(
  "the keyboard opens the home page and comes back",
  TAGS,
  async ({ page }) => {
    await page.goto("/TEST-unknown");
    const heading = page.getByRole("heading", { level: 1 });
    await expect(heading).toBeFocused();
    await page.keyboard.press("Tab");
    const main = page.getByRole("main");
    await expect(main.getByRole("link", { name: "Home" })).toBeFocused();
    await page.keyboard.press("Tab");
    await expect(main.getByRole("link", { name: "Documents" })).toBeFocused();
    await page.keyboard.press("Enter");
    // Nobody is logged in.
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(page).toHaveTitle(/^Welcome - /);
    await expect(heading).toBeFocused();
    await page.goBack();
    await expect(heading).toHaveText(HEADING);
  },
);
