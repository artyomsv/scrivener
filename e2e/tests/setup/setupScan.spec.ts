import type { JSHandle, Locator, Page } from "@playwright/test";
import { expect, test, type VaultCode } from "../../fixtures/vaultCode.ts";
import { openKeyFields, openUnlock } from "../unlock/unlock.ts";
import {
  KEY_CALLS,
  keyFields,
  keySheet,
  openVault,
  press,
  stepHeading,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

const SHOW = "Show my recovery key";
const DONE = "I have the key on paper";
const TYPE = "Type the key from the paper";
const SCAN = "Scan the code with the camera";
const FOUND = "The key from the paper is in the fields. The camera is off.";
const TAGS = { tag: ["@pr", "@no-repeat", "@FR-03", "@NFR-67"] };

/**
 * No computer of CI has a camera. This one films the QR code that the page shows now. The code stays in
 * the page: a text that comes into the test could be in its report.
 */
function filmCode(code: Locator): Promise<JSHandle<MediaStreamTrack>> {
  return code.evaluateHandle((image) => {
    const shape = image.firstElementChild?.getAttribute("d") ?? "";
    const canvas = document.createElement("canvas");
    canvas.width = 640;
    canvas.height = 480;
    const context = canvas.getContext("2d");
    if (shape === "" || context === null) throw new Error("No QR code");
    context.fillStyle = "white";
    context.fillRect(0, 0, 640, 480);
    context.fillStyle = "black";
    context.translate(150, 70);
    context.scale(10, 10);
    const squares = new Path2D(shape);
    const stream = canvas.captureStream();
    const [track] = stream.getVideoTracks();
    if (track === undefined) throw new Error("No picture");
    // A canvas gives a picture only when somebody draws.
    const drawing = setInterval(() => {
      context.fill(squares);
      if (track.readyState === "ended") clearInterval(drawing);
    }, 50);
    navigator.mediaDevices.getUserMedia = () => Promise.resolve(stream);
    return track;
  });
}

/** From the step of the key to its test, with a camera that sees the paper. */
async function openScan(
  page: Page,
  vaultCode: VaultCode,
): Promise<{
  paths: VaultPaths;
  track: JSHandle<MediaStreamTrack>;
}> {
  const paths = new VaultPaths();
  paths.save("ACTIVE");
  await paths.start(page);
  await turnOnSetup(page);
  await page.goto("/setup");
  await openVault(page);
  await press(page, SHOW);
  await vaultCode.readSheet(keySheet(page));
  const track = await filmCode(
    page.getByRole("img", { name: "QR code of the recovery key" }),
  );
  await press(page, DONE);
  await expect(stepHeading(page, TYPE)).toBeFocused();
  paths.calls.length = 0;
  return { paths, track };
}

// The listeners of "test" make it red at a report of the CSP or of Trusted Types.
test(
  "the camera reads the code of the paper, and the key passes",
  TAGS,
  async ({ page, vaultCode }) => {
    const { paths, track } = await openScan(page, vaultCode);
    await press(page, SCAN);
    await expect(page.getByRole("main")).toContainText(FOUND);
    await expect(keyFields(page).last()).toBeFocused();
    expect(await track.evaluate(({ readyState }) => readyState)).toBe("ended");
    expect(paths.calls).toEqual([]);
    expect(await vaultCode.places()).toEqual(["field"]);

    await page.keyboard.press("Enter");
    await expect(
      stepHeading(
        page,
        "If you lose all keys, the data is gone. We cannot help.",
      ),
    ).toBeFocused();
    expect(paths.recoveryKey).toBe("ACTIVE");
    expect(paths.calls).toEqual(KEY_CALLS);
    expect(await vaultCode.places()).toEqual([]);
  },
);

test(
  "the scanner loads at the press, and a computer without a camera still takes a typed key",
  TAGS,
  async ({ page, browserName }) => {
    const loaded: string[] = [];
    page.on("request", (request) => {
      if (request.url().includes("QrScanner")) loaded.push(request.method());
    });
    await openUnlock(page);
    const fields = await openKeyFields(page);
    expect(loaded).toEqual([]);

    await press(page, "Scan the code");
    await expect.poll(() => loaded.length).toBeGreaterThan(0);
    // The start file runs already. A link to it makes WebKit load it a second time, and WebKit writes
    // a line about it 3 seconds later, when this test is over.
    const again = await page.evaluate(() => {
      const starts = [...document.scripts]
        .filter(({ type }) => type === "module")
        .map(({ src }) => src);
      if (starts.length === 0) throw new Error("No start file");
      // Vite puts its links into the head.
      return [...document.head.children].filter(
        (element) =>
          element instanceof HTMLLinkElement && starts.includes(element.href),
      ).length;
    });
    expect(again).toBe(0);
    if (browserName === "chromium") {
      // Our Permissions-Policy lets the page ask. Else the sentence is the one for a refused camera.
      await expect(page.getByRole("main")).toContainText(
        "This device has no camera that the browser can use. Type the key.",
      );
    }
    await fields.first().press("T");
    await expect(fields.first()).toHaveValue("T");
  },
);
