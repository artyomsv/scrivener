import { act, fireEvent, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { renderWithText } from "../../test/renderWithText";
import { readPreference } from "../preferences";
import { LanguageSwitch } from "./LanguageSwitch";

// The text in the page. The spoken lines hold the same words.
const SHOWN = { selector: "span" };
const ENGLISH = "The page cannot change the language now. Try it again.";

// The first file with the German texts hangs, and the second one is good.
vi.mock("../../i18n/locales/de.po", () => new Promise(() => undefined));

afterEach(() => {
  vi.useRealTimers();
});

it("reads the second copy after two presses that waited for the first one", async () => {
  await renderWithText(
    <LiveRegions>
      <LanguageSwitch />
    </LiveRegions>,
    "en",
  );
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const german = screen.getByRole("button", { name: "Deutsch" });
  fireEvent.click(german);
  await act(() => vi.advanceTimersByTimeAsync(3000));
  fireEvent.click(german);
  // The time of the first press is over. The second press has taken its place, so the page says nothing yet.
  await act(() => vi.advanceTimersByTimeAsync(7100));
  expect(screen.queryByText(ENGLISH, SHOWN)).toBeNull();
  await act(() => vi.advanceTimersByTimeAsync(3000));
  screen.getByText(ENGLISH, SHOWN);
  expect(document.documentElement.lang).toBe("en");

  // Both presses read the first copy, and it still hangs.
  fireEvent.click(german);
  await screen.findByRole("group", { name: "Sprache" });
  expect(screen.queryByText(ENGLISH, SHOWN)).toBeNull();
  expect(readPreference("lang")).toBe("de");
});
