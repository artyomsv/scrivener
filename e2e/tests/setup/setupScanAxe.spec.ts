import path from "node:path";
import type { Page } from "@playwright/test";
import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { referencePictures, showWholePage } from "../../fixtures/reference.ts";
import {
  openVault,
  press,
  stepHeading,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const WORDS = {
  en: {
    show: "Show my recovery key",
    done: "I have the key on paper",
    type: "Type the key from the paper",
    check: "Check the key",
    scan: "Scan the code with the camera",
    camera: "Picture of the camera",
    stop: "Stop the camera",
  },
  de: {
    show: "Meinen Wiederherstellungsschlüssel anzeigen",
    done: "Ich habe den Schlüssel auf Papier",
    type: "Geben Sie den Schlüssel vom Papier ein",
    check: "Schlüssel prüfen",
    scan: "Code mit der Kamera scannen",
    camera: "Bild der Kamera",
    stop: "Kamera ausschalten",
  },
};

/** A camera that sees no code, so it stays on. The word in its picture is no key. */
async function useTestCamera(page: Page): Promise<void> {
  await page.evaluate(() => {
    const canvas = document.createElement("canvas");
    canvas.width = 640;
    canvas.height = 480;
    const context = canvas.getContext("2d");
    if (context === null) throw new Error("No canvas");
    context.font = "120px sans-serif";
    const stream = canvas.captureStream();
    // A canvas gives a picture only when somebody draws.
    setInterval(() => {
      context.fillStyle = "gray";
      context.fillRect(0, 0, 640, 480);
      context.fillStyle = "white";
      context.fillText("TEST", 160, 280);
    }, 50);
    navigator.mediaDevices.getUserMedia = () => Promise.resolve(stream);
  });
}

/** The reference has no state with an open camera. So a person looks at the built page alone. */
async function takePictures(page: Page, language: string): Promise<void> {
  for (const picture of referencePictures("p02", "ready")) {
    const { device, theme, width, height } = picture;
    await page.setViewportSize({ width, height });
    await page.emulateMedia({ colorScheme: theme, reducedMotion: "reduce" });
    await showWholePage(page);
    await takePicture(page, {
      path: path.join(
        PICTURES,
        `p02-camera-${language}-${device}-${theme}.png`,
      ),
      fullPage: true,
      animations: "disabled",
      scale: "css",
    });
  }
}

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 while the camera is on: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        const paths = new VaultPaths();
        paths.save("ACTIVE");
        await paths.start(page);
        await turnOnSetup(page);
        await useTestCode(page);
        await page.clock.install();
        await page.goto("/setup");
        await openVault(page);
        await press(page, words.show);
        await press(page, words.done);
        await expect(stepHeading(page, words.type)).toBeVisible();
        // The component library speaks a busy button in an element of its own for 7 seconds.
        await page.clock.runFor("10");
        await useTestCamera(page);
        await press(page, words.scan);
        const camera = page.getByLabel(words.camera, { exact: true });
        await expect(camera).toBeVisible();
        await expect
          .poll(() =>
            camera.evaluate((video: HTMLVideoElement) => video.videoWidth),
          )
          .toBe(640);
        // Else a line of the ground shows between the frame of 2 pixels and the picture.
        const ratio = await camera.evaluate((video) => {
          const { width, height } = video.getBoundingClientRect();
          return (width - 4) / (height - 4);
        });
        expect(ratio).toBeCloseTo(640 / 480, 3);

        await takePictures(page, language);
        expect(await pageFaults(page, "P02")).toEqual([]);

        // Else the checks looked at a page without the camera.
        await expect(camera).toBeVisible();

        // The picture stands between the last field and this button, and it is no stop: one press
        // each way. In Firefox a playing video was two stops, and the second one showed no focus.
        // The 9 fields of the key are the only fields of this step.
        const lastField = page.getByRole("textbox").last();
        const next = page.getByRole("button", {
          name: words.check,
          exact: true,
        });
        await lastField.focus();
        await page.keyboard.press("Tab");
        await expect(next).toBeFocused();
        await page.keyboard.press("Shift+Tab");
        await expect(lastField).toBeFocused();
        await press(page, words.stop);
        await expect(camera).toHaveCount(0);
      },
    );
  });
}
