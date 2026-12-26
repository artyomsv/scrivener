import path from "node:path";
import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { showWholePage } from "../../fixtures/reference.ts";
import { codeField, enterTestCode, openUnlock } from "../unlock/unlock.ts";
import {
  openVault,
  press,
  stepHeading,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

// The longest German texts on the smallest phone. A person looks at the pictures: no test sees that a word
// breaks in a bad place.

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");
const SMALLEST = { width: 320, height: 568 };
const TAGS = { tag: ["@pr", "@NFR-65"] };

test.use({ locale: "de-CH", viewport: SMALLEST });

async function save(page: Page, name: string): Promise<void> {
  await showWholePage(page);
  await takePicture(page, {
    path: path.join(PICTURES, `${name}-320-de.png`),
    scale: "css",
  });
  await page.setViewportSize(SMALLEST);
}

test("German pictures of the recovery key", TAGS, async ({ page }) => {
  const paths = new VaultPaths();
  paths.save("ACTIVE");
  await paths.start(page);
  await turnOnSetup(page);
  await useTestCode(page);
  await page.goto("/setup");
  await expect(
    stepHeading(page, "Richten Sie Ihren Tresor weiter ein"),
  ).toBeVisible();
  await save(page, "p02-continue");
  await openVault(page);
  await press(page, "Meinen Wiederherstellungsschlüssel anzeigen");
  await expect(
    stepHeading(page, "Drucken Sie diesen Schlüssel jetzt"),
  ).toBeVisible();
  await save(page, "p02-key-shown");
});

test("German picture of a refused code", TAGS, async ({ page }) => {
  const paths = await openUnlock(page);
  paths.refuseOnce({ code: "unlock_failed", status: 422 });
  await enterTestCode(codeField(page, "Tresorcode"));
  await expect(page.getByRole("main")).toContainText(
    "Dieser Schlüssel öffnet Ihren Tresor nicht.",
  );
  await save(page, "p03-refused");
});

test("German picture of the privacy page", TAGS, async ({ page }) => {
  await page.goto("/privacy");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await save(page, "p31-privacy");
});
