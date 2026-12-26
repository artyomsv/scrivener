import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { turnOnSetup, VaultPaths } from "./setup.ts";

const OTHER_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

test(
  "T-REF-01 the test of the code beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save();
    await paths.start(page);
    await turnOnSetup(page);
    await page.goto("/setup");
    const field = page.getByLabel("Vault code", { exact: true });
    const main = page.getByRole("main");
    await expect(field).toBeVisible();
    for (const [state, code, sentence] of [
      ["step3", null, "The code is hidden now"],
      ["mistake", OTHER_CODE.replace(/M$/, "N"), "There is a mistake"],
      ["test-failed", OTHER_CODE, "The code did not open the vault."],
    ] as const) {
      if (code !== null) {
        await field.fill(code);
        await field.press("Enter");
      }
      await expect(main).toContainText(sentence);
      expect(await compareWithReference(page, "p02", state)).toEqual([
        `reference-p02-${state}-desktop-light.png`,
      ]);
    }
    // The reference has the dark theme and the phone only for the first step.
    expect(
      await compareWithReference(page, "p02", "ready", "step3-views"),
    ).toHaveLength(3);
  },
);
