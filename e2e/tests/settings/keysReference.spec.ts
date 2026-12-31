import path from "node:path";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import {
  compareWithReference,
  showWholePage,
} from "../../fixtures/reference.ts";
import { KeysVault, openKeys } from "./keys.ts";

const TAGS = { tag: ["@pr", "@NFR-65"] };
const DESKTOP = { width: 1280, height: 900 };
const PHONE = { width: 390, height: 844 };
const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

/** The state here, the one of the reference, and a sentence that shows that the page is ready. */
const STATES = [
  ["unfinished", "unfinished", "Your new vault code is not finished."],
  ["locked", "locked-part", "Unlock to see names and change keys."],
  // The reference has no picture for these two, so they stand beside the normal state.
  ["damaged", "ready", "The name cannot be read."],
  ["one", "ready", "1 key opens your vault now"],
] as const;

test(
  "T-REF-01 the page of the keys beside the reference",
  TAGS,
  async ({ page }) => {
    const vault = new KeysVault();
    await vault.start(page);
    await openKeys(page);
    const main = page.getByRole("main");
    await expect(main).toContainText("2 keys open your vault now");
    expect(await compareWithReference(page, "p23", "ready")).toEqual([
      "reference-p23-ready-desktop-light.png",
      "reference-p23-ready-desktop-dark.png",
      "reference-p23-ready-phone-light.png",
    ]);
    for (const [state, reference, sentence] of STATES) {
      vault.state = state;
      await page.reload();
      await expect(main).toContainText(sentence);
      const names = await compareWithReference(page, "p23", reference, state);
      expect(names).toContain(`reference-p23-${state}-desktop-light.png`);
    }
  },
);

test(
  "T-REF-01 a new name, the error and the loading beside the reference",
  TAGS,
  async ({ page }) => {
    await page.setViewportSize(DESKTOP);
    const vault = new KeysVault();
    vault.state = "named";
    await vault.start(page);
    await openKeys(page);
    await page.getByRole("button", { name: "Change the name" }).click();
    await expect(page.getByRole("textbox", { name: /^Name/ })).toBeFocused();
    expect(
      await compareWithReference(page, "p23", "ready", "new-name"),
    ).toContain("reference-p23-new-name-desktop-light.png");

    vault.state = "error";
    expectRefusal(page, { path: /^\/api\/vault$/, status: 500 });
    await page.reload();
    await expect(page.getByRole("main")).toContainText(
      "The keys cannot be shown.",
    );
    expect(await compareWithReference(page, "p23", "error")).toEqual([
      "reference-p23-error-desktop-light.png",
    ]);

    vault.state = "ready";
    const goOn = vault.hold();
    await page.reload();
    await expect(page.getByRole("heading", { level: 2 })).toHaveText([
      "Topics",
      "Keys",
      "Key",
    ]);
    // The grey rows come only after a short wait.
    await expect(page.getByRole("status")).toContainText("Loading");
    expect(await compareWithReference(page, "p23", "loading")).toEqual([
      "reference-p23-loading-desktop-light.png",
    ]);
    goOn();
    await expect(page.getByRole("main")).toContainText("2 keys open");
  },
);

/** The reference has no German page, so these pictures stand alone. */
const GERMAN = [
  ["ready", "2 Schlüssel öffnen jetzt Ihren Tresor"],
  ["damaged", "Der Name kann nicht gelesen werden."],
  ["unfinished", "Ihr neuer Tresorcode ist nicht fertig."],
  ["locked", "Entsperren Sie den Tresor"],
] as const;

test.describe(() => {
  test.use({ locale: "de-CH" });

  test("the page of the keys in German on a phone", TAGS, async ({ page }) => {
    const vault = new KeysVault();
    await vault.start(page);
    await page.setViewportSize(PHONE);
    await openKeys(page);
    async function picture(name: string): Promise<void> {
      await showWholePage(page);
      await takePicture(page, {
        path: path.join(PICTURES, `p23-${name}-390-de.png`),
        scale: "css",
      });
      await page.setViewportSize(PHONE);
    }

    for (const [state, sentence] of GERMAN) {
      vault.state = state;
      await page.reload();
      await expect(page.getByRole("main")).toContainText(sentence);
      await picture(state);
    }
    // A later read fails: the person comes back to this tab.
    vault.state = "ready";
    await page.reload();
    await expect(page.getByRole("main")).toContainText("2 Schlüssel öffnen");
    vault.state = "error";
    expectRefusal(page, { path: /^\/api\/vault$/, status: 500 });
    await page.evaluate(() => {
      window.dispatchEvent(new Event("visibilitychange"));
    });
    await expect(page.getByRole("main")).toContainText(
      "Die Schlüssel konnten nicht neu gelesen werden.",
    );
    await picture("old-list");

    vault.state = "named";
    await page.reload();
    await page.getByRole("button", { name: /^Tresorcode/ }).click();
    await picture("one-key");
    await page.getByRole("button", { name: "Namen ändern" }).click();
    await expect(page.getByRole("textbox", { name: /^Name/ })).toBeFocused();
    await picture("new-name");
  });
});
