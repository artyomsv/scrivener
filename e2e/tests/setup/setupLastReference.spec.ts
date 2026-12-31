import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import {
  confirmNewKey,
  keyFields,
  openKeyCheck,
  openVault,
  press,
  stepHeading,
  TESTED_CODE,
  TESTED_KEY,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

test(
  "T-REF-01 the last steps of the set-up beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    // 10 states with up to 4 pictures each. WebKit needs more than the 30 seconds of a test for them.
    test.slow();
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    await turnOnSetup(page);
    await useTestCode(page);

    async function compare(state: string, shown = state): Promise<void> {
      const files = await compareWithReference(page, "p02", state, shown);
      expect(files).toContain(`reference-p02-${shown}-desktop-light.png`);
    }

    /** In German, also on a phone. Only the first step of the reference has a picture of a phone. */
    async function compareGerman(shown: string, words: string) {
      await page.getByRole("button", { name: "Deutsch" }).click();
      await expect(page.getByRole("main")).toContainText(words);
      const files = await compareWithReference(page, "p02", "ready", shown);
      expect(files).toContain(`reference-p02-${shown}-phone-light.png`);
      await page.getByRole("button", { name: "English" }).click();
    }

    async function type(key: string): Promise<void> {
      await keyFields(page).first().focus();
      await page.keyboard.type(key);
      await press(page, "Check the key");
    }

    await page.goto("/setup");
    await openVault(page);
    await openKeyCheck(page);
    await compare("step5");
    // Only the first step has pictures of the dark theme and the phone.
    await compare("ready", "step5-views");

    // A second key: the first one can be on a paper.
    await press(page, "Make a new key");
    await press(page, "Show my recovery key");
    await confirmNewKey(page);
    await expect(page.getByRole("main")).toContainText("An older paper");
    await compare("code-shown", "old-paper");
    await compare("ready", "old-paper-views");
    await compareGerman(
      "old-paper-de",
      "Verwechseln Sie es nicht mit dem neuen.",
    );
    await press(page, "I have the key on paper");

    await type(TESTED_CODE);
    await expect(page.getByRole("main")).toContainText(
      "This is your vault code",
    );
    await compare("wrong-kind");

    for (const field of await keyFields(page).all()) await field.clear();
    await type(TESTED_KEY);
    await expect(stepHeading(page, /^If you lose all keys/)).toBeVisible();
    await compare("step6");
    await compare("ready", "step6-views");
    await compareGerman(
      "step6-de",
      "Behalten Sie das Papier «Schlüssel Nr. 2, 01.01.1970».",
    );
  },
);
