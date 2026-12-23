import { mkdirSync } from 'node:fs';
import { expect, expectResult, shoot, test } from './base.mjs';
import { cameraInput, canvasCamera, V10, writeVideo } from './qr.mjs';

const VIDEO = 'out/camera.y4m';
const OTHERS = [
  // The text comes from java-keys.js.
  ['another recovery key', null, 'This is another recovery key, not the TEST sheet.'],
  ['a wrong check group', V10.replace('PKBN', 'PKBM'), 'The check group does not fit.'],
  ['a vault code', V10.replace('PKBN', 'FVAM'), 'This is not a recovery key.'],
  ['another QR code', 'TEST QR CODE', 'This is another QR code, not the TEST sheet.'],
];

/** Shows the picture to the page: a video file in Chromium, a canvas in the others. */
async function withCamera({ page, playwright, browserName, baseURL, viewport }, text, work) {
  if (browserName !== 'chromium') {
    await page.addInitScript(canvasCamera, cameraInput(text));
    await page.goto('camera.html');
    await work(page);
    return;
  }
  mkdirSync('out', { recursive: true });
  writeVideo(VIDEO, text);
  const browser = await playwright.chromium.launch({
    args: [
      '--use-fake-device-for-media-stream',
      '--use-fake-ui-for-media-stream',
      `--use-file-for-fake-video-capture=${VIDEO}`,
    ],
  });
  try {
    const own = await browser.newPage({ baseURL, viewport });
    await own.goto('camera.html');
    await work(own);
  } finally {
    await browser.close();
  }
  await page.goto('camera.html');
}

test('test 4: the camera reads the sheet', async ({ page, playwright, browserName, baseURL, viewport }, info) => {
  await withCamera({ page, playwright, browserName, baseURL, viewport }, V10, async (own) => {
    await own.locator('#start').click();
    const text = await expectResult(own, 'PASSED', 'The camera read the sheet in');
    expect(text).toMatch(/Time from the first picture: \d+\.\d seconds/);
    expect(text).toContain('Picture: 640 x 480');
    expect(text).toContain('CSP violations on this page: 0');
    expect(text).not.toContain('000G');
    console.log(text);
    await shoot(own, info, 'result-4-passed');
  });
});

for (const [name, text, why] of OTHERS) {
  test(`test 4: ${name} is FAILED`, async ({ page, playwright, browserName, baseURL, viewport }, info) => {
    let shown = text;
    if (!shown) {
      await page.goto('keys.html');
      shown = await page.evaluate(async () => {
        const { JAVA_KEYS } = await import('./java-keys.js');
        const row = JAVA_KEYS.find(({ name: id, kind }) => id !== 'V10' && kind === 'RECOVERY_KEY');
        return `DV1:${row.code.replaceAll('-', '')}:1`;
      });
    }
    await withCamera({ page, playwright, browserName, baseURL, viewport }, shown, async (own) => {
      await own.locator('#start').click();
      await expectResult(own, 'FAILED', why);
      if (!text) await shoot(own, info, 'result-4-failed');
    });
  });
}

test('test 4: an empty table is FAILED after Stop', async ({ page, playwright, browserName, baseURL, viewport }, info) => {
  await withCamera({ page, playwright, browserName, baseURL, viewport }, null, async (own) => {
    await own.locator('#start').click();
    await expect(own.locator('#stop')).toBeVisible();
    await own.waitForTimeout(1000);
    if (browserName === 'chromium') await shoot(own, info, 'camera-running');
    await own.locator('#stop').click();
    expect(await expectResult(own, 'FAILED', 'You stopped')).toContain('Read by: nothing');
    await expect(own.locator('#video')).toBeHidden();
  });
});

test('test 4: an empty table is FAILED after 60 seconds', async ({ page, playwright, browserName, baseURL, viewport }, info) => {
  test.skip(info.project.name !== 'chromium-390', 'One minute is enough once');
  test.setTimeout(100_000);
  await withCamera({ page, playwright, browserName, baseURL, viewport }, null, async (own) => {
    await own.locator('#start').click();
    await expect(own.locator('#verdict')).toHaveText('FAILED', { timeout: 80_000 });
    await expectResult(own, 'FAILED', 'No code was read in 60 seconds.');
  });
});

test('test 4: a camera that is not permitted is FAILED', async ({ page }) => {
  await page.addInitScript(() => {
    const getUserMedia = () => Promise.reject(new DOMException('TEST', 'NotAllowedError'));
    Object.defineProperty(navigator, 'mediaDevices', { value: { getUserMedia } });
  });
  await page.goto('camera.html');
  await page.locator('#start').click();
  await expectResult(page, 'FAILED', 'This browser cannot do it: NotAllowedError');
});

for (const [name, value, reader] of [
  ['its own reader', V10, 'the browser'],
  ['a broken reader', null, 'jsQR'],
]) {
  test(`test 4: a browser with ${name}`, async ({ page }) => {
    await page.addInitScript(canvasCamera, cameraInput(V10));
    await page.addInitScript((rawValue) => {
      window.BarcodeDetector = class {
        static getSupportedFormats = async () => ['qr_code'];
        detect = async () => {
          if (!rawValue) throw new Error('TEST');
          return [{ rawValue }];
        };
      };
    }, value);
    await page.goto('camera.html');
    await page.locator('#start').click();
    const text = await expectResult(page, 'PASSED', 'The camera read the sheet in');
    expect(text).toContain(`Read by: ${reader}`);
    expect(text).toContain('Browser has its own QR reader: yes');
  });
}
