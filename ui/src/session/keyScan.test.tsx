import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { decodeQR } from "qr/decode.js";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Language } from "../i18n/language";
import { type FakeCamera, startFakeCamera } from "../test/fakeCamera";
import { isHeldByReact } from "../test/heldByReact";
import { renderWithText } from "../test/renderWithText";
import { watchConsole } from "../test/watchConsole";
import { endOpenPeriod, openPeriod } from "./openPeriod";
import { RecoveryKeyForm } from "./RecoveryKeyForm";
import { sendUnlockKey } from "./unlockKey";
import type { CheckStarter } from "./vaultCode";

vi.mock("./unlockKey", () => ({ sendUnlockKey: vi.fn() }));
vi.mock("qr/decode.js", () => ({ decodeQR: vi.fn() }));

// V10 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const GROUPS = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN".split("-");
const CODE = `DV1:${GROUPS.join("")}:1`;
const EMPTY = Array(9).fill("");
const FOUND = "The key from the paper is in the fields. The camera is off.";

const startCheck = vi.fn<CheckStarter>();
const onPassed = vi.fn();
let camera: FakeCamera;

beforeEach(() => {
  camera = startFakeCamera();
  startCheck
    .mockReset()
    .mockResolvedValue({ checkId: "TEST-check", vaultId: "TEST-vault" });
  onPassed.mockReset();
  vi.mocked(sendUnlockKey).mockReset().mockResolvedValue("TEST answer");
  vi.mocked(decodeQR)
    .mockReset()
    .mockImplementation(() => {
      throw new Error("TEST no code");
    });
});

function show(language: Language = "en") {
  return renderWithText(
    <RecoveryKeyForm
      use="UNLOCK"
      submitLabel="TEST go"
      startCheck={startCheck}
      onPassed={onPassed}
      onStopped={vi.fn()}
      faultText={() => "TEST fault"}
      isBlocked={false}
    />,
    language,
  );
}

function values(): string[] {
  return screen
    .getAllByRole<HTMLInputElement>("textbox")
    .map(({ value }) => value);
}

function firstField(): HTMLElement {
  const [field] = screen.getAllByRole("textbox");
  if (field === undefined) throw new Error("No field");
  return field;
}

function button(name: string): HTMLElement {
  return screen.getByRole("button", { name });
}

function press(name: string): void {
  fireEvent.click(button(name));
}

/** The camera is on, and the page took a picture. */
async function scan(): Promise<void> {
  press("Scan the code");
  await waitFor(() => {
    expect(decodeQR).toHaveBeenCalled();
  });
}

async function expectOff(sentence: string): Promise<void> {
  await waitFor(() => {
    expect(camera.stopTrack).toHaveBeenCalledOnce();
  });
  expect(screen.getByRole("status").textContent).toBe(sentence);
  expect(screen.queryByLabelText("Picture of the camera")).toBeNull();
  button("Scan the code");
}

it("the picture of the camera is no stop of the Tab key", async () => {
  await show();
  await scan();
  // The attribute, because jsdom gives each video the number -1.
  expect(
    screen.getByLabelText("Picture of the camera").getAttribute("tabindex"),
  ).toBe("-1");
});

it("asks for no camera before the press", async () => {
  await show();
  expect(camera.getUserMedia).not.toHaveBeenCalled();
  expect(screen.getByRole("status").textContent).toBe("");
});

describe("a result", () => {
  it("is only text in the fields, and nothing is sent", async () => {
    await show();
    fireEvent.input(firstField(), {
      target: { value: "TEST" },
    });
    vi.mocked(decodeQR).mockReturnValue(CODE);
    await scan();
    await expectOff(FOUND);
    expect(values()).toEqual(GROUPS);
    expect(document.activeElement).toBe(screen.getAllByRole("textbox").at(-1));
    expect(startCheck).not.toHaveBeenCalled();
  });

  it("opens the vault after the press of the person", async () => {
    await show();
    vi.mocked(decodeQR).mockReturnValue(CODE);
    await scan();
    await expectOff(FOUND);
    press("TEST go");
    await waitFor(() => {
      expect(onPassed).toHaveBeenCalledOnce();
    });
    expect(startCheck).toHaveBeenCalledExactlyOnceWith("RECOVERY_KEY");
    expect(values()).toEqual(EMPTY);
  });

  it("with a wrong check group stops like a typed one", async () => {
    await show();
    vi.mocked(decodeQR).mockReturnValue(CODE.replace("PKBN", "PKBM"));
    await scan();
    await expectOff(FOUND);
    press("TEST go");
    await screen.findByText(/^One of the groups/);
    expect(startCheck).not.toHaveBeenCalled();
  });

  it("T-VCO-12 is in no line of the console and not in React", async () => {
    const lines = watchConsole();
    const { container } = await show();
    vi.mocked(decodeQR).mockReturnValue(CODE);
    await scan();
    await expectOff(FOUND);
    const page = new XMLSerializer().serializeToString(document);
    for (const group of GROUPS) {
      expect(lines.flat().map(String).join(" ")).not.toContain(group);
      expect(isHeldByReact(container, group)).toBe(false);
      expect(page.includes(group)).toBe(false);
    }
  });
});

it("never shows the text of another code, and goes on", async () => {
  await show();
  vi.mocked(decodeQR).mockReturnValue("https://example.org/CANARY-address");
  await scan();
  await screen.findByText(/^This is another code\./);
  expect(document.body.textContent).not.toContain("CANARY");
  expect(screen.queryByRole("link")).toBeNull();
  expect(values()).toEqual(EMPTY);
  expect(camera.stopTrack).not.toHaveBeenCalled();
  vi.mocked(decodeQR).mockReturnValue(CODE);
  await screen.findByText(FOUND);
  expect(values()).toEqual(GROUPS);
});

describe("the camera goes off", () => {
  it("at Escape, and the key goes to nobody else", async () => {
    const outside = vi.fn();
    await show();
    document.body.addEventListener("keydown", outside);
    await scan();
    fireEvent.keyDown(button("Stop the camera"), { key: "Escape" });
    await expectOff("The camera is off.");
    expect(outside).not.toHaveBeenCalled();
    fireEvent.keyDown(button("Scan the code"), { key: "Escape" });
    expect(outside).toHaveBeenCalledOnce();
    document.body.removeEventListener("keydown", outside);
  });

  it("at its button", async () => {
    await show();
    await scan();
    press("Stop the camera");
    await expectOff("The camera is off.");
  });

  it("when the page is hidden", async () => {
    await show();
    await scan();
    vi.spyOn(document, "hidden", "get").mockReturnValue(true);
    fireEvent(document, new Event("visibilitychange"));
    await expectOff("The camera stopped because this page was hidden.");
  });

  it("at a lock", async () => {
    await show();
    await scan();
    act(() => {
      endOpenPeriod();
    });
    await expectOff("The camera is off.");
  });

  it("when another tab locks, although this page is locked already", async () => {
    await show();
    await scan();
    const { signal } = openPeriod();
    const otherTab = new BroadcastChannel("docvault");
    otherTab.postMessage({ type: "opened" });
    otherTab.postMessage({ type: "locked" });
    await expectOff("The camera is off.");
    // A lock call or an unlock of this page may run.
    expect(signal.aborted).toBe(false);
    otherTab.close();
  });

  it("when the page goes away", async () => {
    const { unmount } = await show();
    await scan();
    unmount();
    await waitFor(() => {
      expect(camera.stopTrack).toHaveBeenCalledOnce();
    });
  });

  it("when the person sends a typed key", async () => {
    await show();
    await scan();
    fireEvent.paste(firstField(), {
      clipboardData: { getData: () => GROUPS.join("-") },
    });
    press("TEST go");
    await waitFor(() => {
      expect(onPassed).toHaveBeenCalledOnce();
    });
    // The button is there again. A scan that did not end would start a second camera now.
    await screen.findByRole("button", { name: "Scan the code" });
    expect(camera.stopTrack).toHaveBeenCalledOnce();
    expect(camera.getUserMedia).toHaveBeenCalledOnce();
  });

  it("at a double press, and the typed key is sent once", async () => {
    const answer = Promise.withResolvers<string>();
    vi.mocked(sendUnlockKey).mockReturnValue(answer.promise);
    const { container } = await show();
    await scan();
    fireEvent.paste(firstField(), {
      clipboardData: { getData: () => GROUPS.join("-") },
    });
    const go = button("TEST go");
    fireEvent.click(go);
    fireEvent.click(go);
    // The busy button takes no press. This is a second try that does not use it.
    const form = container.querySelector("form");
    if (form === null) throw new Error("No form");
    fireEvent.submit(form);
    await waitFor(() => {
      expect(camera.stopTrack).toHaveBeenCalledOnce();
      expect(sendUnlockKey).toHaveBeenCalled();
    });
    answer.resolve("TEST answer");
    await waitFor(() => {
      expect(onPassed).toHaveBeenCalled();
    });
    expect(startCheck).toHaveBeenCalledExactlyOnceWith("RECOVERY_KEY");
    expect(sendUnlockKey).toHaveBeenCalledOnce();
    expect(onPassed).toHaveBeenCalledOnce();
    expect(camera.stopTrack).toHaveBeenCalledOnce();
    expect(camera.getUserMedia).toHaveBeenCalledOnce();
  });
});

it("a refused camera leaves the fields as they are", async () => {
  camera.getUserMedia.mockRejectedValue(
    Object.assign(new Error("TEST"), { name: "NotAllowedError" }),
  );
  await show();
  fireEvent.input(firstField(), {
    target: { value: "TEST" },
  });
  press("Scan the code");
  await screen.findByText(/^The browser does not let this page use the camera/);
  expect(values()[0]).toBe("TEST");
  for (const field of screen.getAllByRole<HTMLInputElement>("textbox")) {
    expect(field.disabled).toBe(false);
  }
  button("Scan the code");
});

it("has all texts in German", async () => {
  const { container } = await show("de");
  press("Code scannen");
  await screen.findByText(/^Halten Sie den QR-Code/);
  button("Kamera ausschalten");
  expect(container.textContent).not.toMatch(/recovery_key\./);
});
