import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { RouterProvider as LinkProvider } from "react-aria-components";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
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
const KEEP_CODE =
  "If your vault code did not pass its test, the app makes a new code the next time. Keep the code that you saved until a new code has passed its test.";
const KEEP_KEY =
  "Your vault code stays, and you need it too. If your recovery key did not pass its test, the app makes a new key the next time. Keep the paper until a new key has passed its test.";
const GOES_ON = "The set-up then goes on.";
const WITH_CODE = `${GOES_ON} You also need your vault code.`;
/** Nobody knows here that a code or key is of no use, so nobody may be told to end it. */
const ORDERS =
  /delete|destroy|throw|remove|lost|of no use|lösch|vernicht|zerstör|zerreiss|wegwerf|entfern|verloren|nützt/i;

const PARTS = [
  "PRIVACY",
  "LOADING",
  "HIDDEN",
  "SHOWN",
  "AGAIN",
  "CHECK",
  "ENDED",
  "CONTINUE",
  "KEY_ENDED",
  "KEY_HIDDEN",
  "KEY_SHOWN",
  "KEY_CHECK",
  "WARNING",
];

const onLeaving = vi.fn();

beforeEach(startService);
beforeEach(() => {
  onLeaving.mockClear();
});
afterEach(() => {
  vi.useRealTimers();
});

describe("the question before the logout", () => {
  it.each([
    ["PRIVACY", GOES_ON],
    ["HIDDEN", GOES_ON],
    ["AGAIN", GOES_ON],
    ["ENDED", GOES_ON],
    ["SHOWN", KEEP_CODE],
    ["CHECK", KEEP_CODE],
    ["CONTINUE", WITH_CODE],
    ["KEY_ENDED", WITH_CODE],
    ["KEY_HIDDEN", WITH_CODE],
    ["KEY_SHOWN", KEEP_KEY],
    ["KEY_CHECK", KEEP_KEY],
    ["WARNING", "Your vault is ready. You then open it with your vault code."],
  ])("in the part %s", async (part, sentence) => {
    await renderWithText(<StopSetup part={part} onLeaving={onLeaving} />, "en");
    expect(screen.queryByRole("link")).toBeNull();
    press(LATER);
    const dialog = await screen.findByRole("dialog", { name: `${LATER}?` });
    expect(dialog.textContent).toContain("This logs you out.");
    screen.getByText(sentence);
    const logOut = screen.getByRole("link", { name: "Log out" });
    expect(logOut.getAttribute("href")).toBe("/api/auth/logout");
  });

  it.each(["en", "de"] as const)(
    "never tells the person to end a code or a paper: %s",
    async (language) => {
      const words = { en: LATER, de: "Aufhören und später weitermachen" };
      for (const part of PARTS) {
        const { unmount } = await renderWithText(
          <StopSetup part={part} onLeaving={onLeaving} />,
          language,
        );
        press(words[language]);
        const { textContent } = await screen.findByRole("dialog");
        expect(textContent.length).toBeGreaterThan(100);
        expect(textContent).not.toMatch(ORDERS);
        unmount();
      }
    },
  );

  it("shows the logout while it runs, and nobody can stop it", async () => {
    const navigate = vi.fn();
    await renderWithText(
      <LinkProvider navigate={navigate}>
        <StopSetup part="CHECK" onLeaving={onLeaving} />
      </LinkProvider>,
      "en",
    );
    press(LATER);
    fireEvent.click(await screen.findByRole("link", { name: "Log out" }));
    await screen.findByRole("button", { name: /^Logging you out/ });
    expect(onLeaving.mock.calls).toEqual([[true, false]]);
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate.mock.calls[0]?.[0]).toBe("/api/auth/logout");
    expect(screen.queryByRole("button", { name: "Stay here" })).toBeNull();
    fireEvent.keyDown(document.activeElement ?? document.body, {
      key: "Escape",
    });
    screen.getByRole("dialog");
    // "Back" can bring this page again.
    act(() => {
      window.dispatchEvent(new Event("pagehide"));
    });
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(onLeaving.mock.calls).toEqual([
      [true, false],
      [false, false],
    ]);
    press(LATER);
    await screen.findByRole("link", { name: "Log out" });
  });

  it("asks again when the logout does not come", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    await renderWithText(
      <LinkProvider navigate={vi.fn()}>
        <StopSetup part="CHECK" onLeaving={onLeaving} />
      </LinkProvider>,
      "en",
    );
    press(LATER);
    fireEvent.click(await screen.findByRole("link", { name: "Log out" }));
    await screen.findByRole("button", { name: /^Logging you out/ });
    await act(() => vi.advanceTimersByTimeAsync(7000));
    screen.getByRole("button", { name: /^Logging you out/ });
    await act(() => vi.advanceTimersByTimeAsync(3000));
    screen.getByRole("link", { name: "Log out" });
    // The logout can still have ended the login.
    expect(onLeaving.mock.calls).toEqual([
      [true, false],
      [false, true],
    ]);
    press("Stay here");
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  // Then the browser opens another tab or saves a file.
  it.each(["altKey", "ctrlKey", "metaKey", "shiftKey"])(
    "a click with %s is no logout of this page",
    async (key) => {
      await renderWithText(
        <StopSetup part="CHECK" onLeaving={onLeaving} />,
        "en",
      );
      press(LATER);
      const link = await screen.findByRole("link", { name: "Log out" });
      // jsdom cannot open a page.
      const stop = (event: Event) => {
        event.preventDefault();
      };
      window.addEventListener("click", stop);
      fireEvent.click(link, { [key]: true });
      window.removeEventListener("click", stop);
      expect(onLeaving.mock.calls).toEqual([[false, false]]);
      screen.getByRole("button", { name: "Stay here" });
    },
  );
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
    await screen.findByText(KEEP_KEY);
    leave();
    expect(screen.queryByRole("dialog")).toBeNull();
    await heading("Print this key now");
  }
});

it("asks who the user is when the logout is slow", async () => {
  let reads = 0;
  const me = service.answers["GET /api/me"];
  Object.defineProperty(service.answers, "GET /api/me", {
    get: () => {
      reads += 1;
      return me;
    },
  });
  await openStep();
  vi.useFakeTimers({ shouldAdvanceTime: true });
  press(LATER);
  // jsdom cannot open a page.
  const stop = (event: Event) => {
    event.preventDefault();
  };
  window.addEventListener("click", stop);
  fireEvent.click(await screen.findByRole("link", { name: "Log out" }));
  window.removeEventListener("click", stop);
  reads = 0;
  await act(() => vi.advanceTimersByTimeAsync(7000));
  expect(reads).toBe(0);
  await act(() => vi.advanceTimersByTimeAsync(3000));
  expect(reads).toBeGreaterThan(0);
});

it("has the question in German", async () => {
  const { container } = await renderWithText(
    <StopSetup part="SHOWN" onLeaving={onLeaving} />,
    "de",
  );
  press("Aufhören und später weitermachen");
  await screen.findByText(
    /^Wenn Ihr Tresorcode die Prüfung nicht bestanden hat/,
  );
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
