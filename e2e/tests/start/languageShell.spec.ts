import { expect, test } from "../../fixtures/listeners.ts";
import { makeFaults, VaultPaths } from "../../fixtures/vaultPaths.ts";
import { breakFirstFile, buttonOf, expectTheProblem } from "./languageLate.ts";

test.use({ locale: "en-GB" });

/** The side bar and the parts of a page after the login. The header with the languages comes before it. */
const SHELL = /\/assets\/shellParts-[^/]*\.js$/;

test(
  "the text about the language stays when the file of the shell comes after it",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await new VaultPaths().start(page);
    await makeFaults(page);
    const shell = Promise.withResolvers<undefined>();
    await page.route(SHELL, async (route) => {
      await shell.promise;
      await route.continue();
    });
    // Firefox holds "load" back until the file has come.
    await page.goto("/setup", { waitUntil: "commit" });
    const waiting = page.getByRole("heading", { name: "The page is loading." });
    await expect(waiting).toBeVisible();

    await breakFirstFile(page, "de");
    await buttonOf(page, "de").click();
    await expectTheProblem(page, "banner");
    await expect(waiting).toBeVisible();

    shell.resolve(undefined);
    await expect(waiting).toHaveCount(0);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expectTheProblem(page, "banner");
    await expect(buttonOf(page, "en")).toBeVisible();
    await expect(buttonOf(page, "de")).toBeVisible();
  },
);
