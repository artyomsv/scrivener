import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import {
  newCodeField,
  press,
  showCode,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

const VIEWS = ["desktop-light", "desktop-dark", "phone-light"];

function pictures(state: string): string[] {
  return VIEWS.map((view) => `reference-p02-${state}-${view}.png`);
}

test(
  "T-REF-01 the first two steps of the set-up beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await new VaultPaths().start(page);
    await turnOnSetup(page);
    await useTestCode(page);
    await page.goto("/setup");
    await expect(
      page.getByRole("button", { name: "I have read this" }),
    ).toBeVisible();
    expect(await compareWithReference(page, "p02", "ready")).toEqual(
      pictures("ready"),
    );

    await press(page, "I have read this");
    expect(await compareWithReference(page, "p02", "step2")).toEqual([
      "reference-p02-step2-desktop-light.png",
    ]);
    await page.reload();
    await showCode(page);
    await expect(newCodeField(page)).toHaveValue(/^000G-40R4-/);
    expect(await compareWithReference(page, "p02", "code-shown")).toEqual([
      "reference-p02-code-shown-desktop-light.png",
    ]);
    // The reference has the dark theme and the phone only for the first step.
    expect(
      await compareWithReference(page, "p02", "ready", "code-shown-views"),
    ).toEqual(pictures("code-shown-views"));
  },
);
