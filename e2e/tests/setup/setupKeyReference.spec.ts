import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import {
  openVault,
  press,
  stepHeading,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

const CONTINUE = "Continue with your set-up";

test.describe(() => {
  test.use({ locale: "de-CH" });

  test(
    "T-REF-01 step 4 in German, also on a phone",
    { tag: ["@pr", "@NFR-65"] },
    async ({ page }) => {
      const paths = new VaultPaths();
      paths.save("ACTIVE");
      await paths.start(page);
      await turnOnSetup(page);
      await page.goto("/setup");
      await openVault(page);
      await expect(page.getByRole("main")).toContainText(
        "Nur ein Tresorcode öffnet jetzt Ihren Tresor",
      );
      // Only the first step of the reference has a picture of a phone.
      const files = await compareWithReference(
        page,
        "p02",
        "ready",
        "step4-de",
      );
      expect(files).toContain("reference-p02-step4-de-phone-light.png");
    },
  );
});

test(
  "T-REF-01 the recovery key beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    await turnOnSetup(page);
    await useTestCode(page);

    async function compare(state: string, shown = state): Promise<void> {
      const files = await compareWithReference(page, "p02", state, shown);
      expect(files).toContain(`reference-p02-${shown}-desktop-light.png`);
    }

    await page.goto("/setup");
    await expect(stepHeading(page, CONTINUE)).toBeVisible();
    await compare("continue");
    await openVault(page);
    await expect(
      page.getByRole("button", { name: "Show my recovery key" }),
    ).toBeVisible();
    await compare("step4");

    paths.refuseOnce({ code: "vault_locked", status: 423 });
    await press(page, "Show my recovery key");
    await expect(stepHeading(page, CONTINUE)).toBeVisible();
    await compare("session-ended");

    await openVault(page);
    await press(page, "Show my recovery key");
    await expect(stepHeading(page, "Print this key now")).toBeVisible();
    // The reference has no picture of the shown key. The sheet of the code is the nearest one, and only
    // the first step has the dark theme and the phone.
    await compare("code-shown", "key-shown");
    await compare("ready", "key-shown-views");
    await page.emulateMedia({ media: "print" });
    await compare("code-shown", "key-on-paper");
  },
);
