import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import type { ComponentType } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { type FakeCamera, startFakeCamera } from "../test/fakeCamera";
import { renderWithText } from "../test/renderWithText";
import { loadScanner } from "./loadScanner";
import { endOpenPeriod } from "./openPeriod";
import { QrScanner, type QrScannerProps } from "./QrScanner";
import { RecoveryKeyForm } from "./RecoveryKeyForm";

vi.mock("./loadScanner", () => ({ loadScanner: vi.fn() }));

const OFF = "The camera is off.";
const HIDDEN = "The camera stopped because this page was hidden.";

let camera: FakeCamera;
let file: PromiseWithResolvers<ComponentType<QrScannerProps>>;

beforeEach(async () => {
  camera = startFakeCamera();
  file = Promise.withResolvers();
  vi.mocked(loadScanner).mockReset().mockReturnValue(file.promise);
  await renderWithText(
    <RecoveryKeyForm
      use="UNLOCK"
      submitLabel="TEST go"
      startCheck={vi.fn()}
      onPassed={vi.fn()}
      onStopped={vi.fn()}
      faultText={() => "TEST fault"}
      isBlocked={false}
    />,
    "en",
  );
});

function press(name: string): void {
  fireEvent.click(screen.getByRole("button", { name }));
}

function sentence(): string | null {
  return screen.getByRole("status").textContent;
}

/** The file of the camera comes now, after all that the person did. */
async function arrive(): Promise<void> {
  await act(async () => {
    file.resolve(QrScanner);
    await file.promise;
  });
}

function hide(): void {
  vi.spyOn(document, "hidden", "get").mockReturnValue(true);
}

it("a late file still turns the camera on", async () => {
  press("Scan the code");
  expect(camera.getUserMedia).not.toHaveBeenCalled();
  await arrive();
  await waitFor(() => {
    expect(camera.getUserMedia).toHaveBeenCalledOnce();
  });
});

describe("the camera never goes on if the file comes after", () => {
  it.each([
    ["a lock", OFF, endOpenPeriod],
    [
      "Escape",
      OFF,
      () => {
        fireEvent.keyDown(document.body, { key: "Escape" });
      },
    ],
    [
      "the button",
      OFF,
      () => {
        press("Stop the camera");
      },
    ],
    [
      "a hidden page",
      HIDDEN,
      () => {
        hide();
        fireEvent(document, new Event("visibilitychange"));
      },
    ],
  ])("%s", async (_, wanted, stop) => {
    press("Scan the code");
    act(stop);
    await arrive();
    expect(camera.getUserMedia).not.toHaveBeenCalled();
    expect(screen.queryByLabelText("Picture of the camera")).toBeNull();
    expect(sentence()).toBe(wanted);
    screen.getByRole("button", { name: "Scan the code" });
  });
});

it("a page that is hidden at the press gets no camera", async () => {
  hide();
  press("Scan the code");
  await arrive();
  expect(camera.getUserMedia).not.toHaveBeenCalled();
  expect(sentence()).toBe(HIDDEN);
});

describe("a file that does not come", () => {
  async function fail(): Promise<void> {
    await act(async () => {
      file.reject(new Error("TEST"));
      await file.promise.catch(() => null);
    });
  }

  it("has its own sentence, and the fields still work", async () => {
    press("Scan the code");
    await fail();
    expect(sentence()).toBe(
      "The part for the camera could not be loaded. Type the key, or load this page again.",
    );
    for (const field of screen.getAllByRole<HTMLInputElement>("textbox")) {
      expect(field.disabled).toBe(false);
    }
  });

  it("says nothing after a stop", async () => {
    press("Scan the code");
    press("Stop the camera");
    await fail();
    expect(sentence()).toBe(OFF);
  });
});
