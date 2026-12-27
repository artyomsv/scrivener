import type { Locator } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { openKeyFields, openUnlock } from "./unlock.ts";

const FIELDS = 9;
/** The widest letter that a key can have. This is no key: its check group is wrong. */
const GROUP = "WWWW";

const NAMES = {
  en: ["Use the recovery key", "Recovery key"],
  de: ["Wiederherstellungsschlüssel verwenden", "Wiederherstellungsschlüssel"],
} as const;

/** The numbers of the fields that cut their text. */
function cutFields(fields: Locator): Promise<number[]> {
  return fields.evaluateAll(async (all) => {
    await document.fonts.ready;
    return all.flatMap((field, index) =>
      field.scrollWidth > field.clientWidth ? [index + 1] : [],
    );
  });
}

/** The state of the font of the fields. With another font, the width would prove nothing. */
function fontStates(fields: Locator): Promise<string[]> {
  return fields.first().evaluate(async (field) => {
    await document.fonts.ready;
    const [family = ""] = getComputedStyle(field).fontFamily.split(",");
    const plain = (name: string): string => name.replaceAll(/["']/g, "").trim();
    return [...document.fonts]
      .filter((font) => plain(font.family) === plain(family))
      .map(({ status }) => status);
  });
}

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });

    test(
      `each field of the recovery key shows 4 wide letters: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await openUnlock(page);
        const [button, group] = NAMES[language];
        const fields = await openKeyFields(page, button, group);
        await expect(fields).toHaveCount(FIELDS);
        for (const field of await fields.all()) await field.fill(GROUP);
        expect(await fontStates(fields)).toEqual(["loaded"]);
        for (const width of [1280, 320]) {
          await page.setViewportSize({ width, height: 900 });
          expect(await cutFields(fields)).toEqual([]);
        }

        // The border of a mistake takes room too.
        await fields.last().press("Enter");
        for (const field of await fields.all()) {
          await expect(field).toHaveAttribute("aria-invalid", "true");
        }
        for (const width of [320, 1280]) {
          await page.setViewportSize({ width, height: 900 });
          expect(await cutFields(fields)).toEqual([]);
        }

        // A field that is too narrow is found.
        await fields.nth(3).evaluate((field) => {
          field.style.width = "3rem";
        });
        expect(await cutFields(fields)).toEqual([4]);
      },
    );
  });
}
