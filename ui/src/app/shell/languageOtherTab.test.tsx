import { act, fireEvent, screen } from "@testing-library/react";
import { afterEach, expect, it, onTestFinished, vi } from "vitest";
import { makeQueryClient } from "../../api/queryClient";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { renderWithText } from "../../test/renderWithText";
import { listenForLocks } from "../pageLockEvents";
import { storePreference } from "../preferences";
import { LanguageSwitch } from "./LanguageSwitch";

// The text in the page. The spoken lines hold the same words.
const SHOWN = { selector: "span" };
const ENGLISH = "The page cannot change the language now. Try it again.";

// The first file with the German texts hangs.
vi.mock("../../i18n/locales/de.po", () => new Promise(() => undefined));

afterEach(() => {
  vi.useRealTimers();
});

it("a message of another tab does not end a press that still waits", async () => {
  const otherTab = new BroadcastChannel("docvault");
  onTestFinished(listenForLocks(makeQueryClient()));
  onTestFinished(() => {
    otherTab.close();
  });
  storePreference("lang", "en");
  await renderWithText(
    <LiveRegions>
      <LanguageSwitch />
    </LiveRegions>,
    "en",
  );
  vi.useFakeTimers({ shouldAdvanceTime: true });
  fireEvent.click(screen.getByRole("button", { name: "Deutsch" }));
  await act(() => vi.advanceTimersByTimeAsync(3000));

  // First only the theme, then the same language. The theme proves that the message was heard.
  for (const [theme, language] of [
    ["dark", "en"],
    ["light", "de"],
  ] as const) {
    storePreference("theme", theme);
    storePreference("lang", language);
    otherTab.postMessage({ type: "preferences" });
    await vi.waitFor(() => {
      expect(document.documentElement.dataset["theme"]).toBe(theme);
    });
  }
  await act(() => vi.advanceTimersByTimeAsync(7100));
  screen.getByText(ENGLISH, SHOWN);
});
