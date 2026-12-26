import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it } from "vitest";
import {
  heading,
  open,
  openStep,
  press,
  service,
  SHOW,
  startService,
  vaultWith,
} from "../../test/fakeSetup";
import { renderWithText } from "../../test/renderWithText";
import { StopSetup } from "./StopSetup";

const LATER = "Stop and continue later";
const CODE_LOST = /^Your vault code is not tested, so it is lost\./;
const KEY_LOST = /^Your vault code stays\. Your recovery key is not tested/;
const GOES_ON = "The set-up then goes on.";

beforeEach(startService);

describe("the question before the logout", () => {
  it.each([
    ["PRIVACY", GOES_ON],
    ["HIDDEN", GOES_ON],
    ["SHOWN", CODE_LOST],
    ["CHECK", CODE_LOST],
    ["CONTINUE", GOES_ON],
    ["KEY_HIDDEN", GOES_ON],
    ["KEY_SHOWN", KEY_LOST],
    ["KEY_CHECK", KEY_LOST],
    ["WARNING", "Your vault is ready. You then open it with your vault code."],
  ])("in the part %s", async (part, sentence) => {
    await renderWithText(<StopSetup part={part} />, "en");
    expect(screen.queryByRole("link")).toBeNull();
    press(LATER);
    const dialog = await screen.findByRole("dialog", { name: `${LATER}?` });
    expect(dialog.textContent).toContain("This logs you out.");
    screen.getByText(sentence);
    const logOut = screen.getByRole("link", { name: "Log out" });
    expect(logOut.getAttribute("href")).toBe("/api/auth/logout");
  });
});

it("stays on the page with the key after Escape and after the button", async () => {
  await openStep();
  press(SHOW);
  await heading("Print this key now");
  for (const leave of [
    () => {
      const focused = document.activeElement ?? document.body;
      fireEvent.keyDown(focused, { key: "Escape" });
    },
    () => {
      press("Stay here");
    },
  ]) {
    press(LATER);
    await screen.findByText(KEY_LOST);
    leave();
    expect(screen.queryByRole("dialog")).toBeNull();
    await heading("Print this key now");
  }
});

it("has the question in German", async () => {
  const { container } = await renderWithText(<StopSetup part="SHOWN" />, "de");
  press("Aufhören und später weitermachen");
  await screen.findByText(/^Ihr Tresorcode ist nicht geprüft/);
  expect(container.ownerDocument.body.textContent).not.toMatch(
    /(setup|action)\.[a-z]/,
  );
});

it("never offers to start again when the vault is ready", async () => {
  const ready = {
    ...vaultWith(
      { id: "TEST-1", kind: "VAULT_CODE", state: "ACTIVE" },
      { id: "TEST-2", kind: "RECOVERY_KEY", state: "ACTIVE" },
    ),
    state: "ACTIVE",
  };
  let reads = 0;
  Object.defineProperty(service.answers, "GET /api/vault", {
    get: () => {
      reads += 1;
      return ready;
    },
  });
  await open();
  await waitFor(() => {
    expect(reads).toBeGreaterThan(0);
  });
  // Time for the page to show the answer.
  await act(() => new Promise((resolve) => setTimeout(resolve, 50)));
  expect(screen.queryByText("Start again")).toBeNull();
  expect(screen.queryByText("This code is lost")).toBeNull();
});
