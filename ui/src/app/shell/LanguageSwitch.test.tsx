import { act, fireEvent, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { renderWithText } from "../../test/renderWithText";
import { readPreference } from "../preferences";
import { LanguageSwitch } from "./LanguageSwitch";

// The text in the page. The spoken lines hold the same words.
const SHOWN = { selector: "span" };
const ENGLISH = "The page cannot change the language now. Try it again.";
const GERMAN =
  "Die Seite kann die Sprache jetzt nicht wechseln. Versuchen Sie es noch einmal.";

// The first file with the German texts hangs, and the second one is good.
vi.mock("../../i18n/locales/de.po", () => new Promise(() => undefined));

afterEach(() => {
  vi.useRealTimers();
});

it("says in both languages that the texts do not come, and tries again", async () => {
  await renderWithText(
    <LiveRegions>
      <LanguageSwitch />
    </LiveRegions>,
    "en",
  );
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const german = screen.getByRole("button", { name: "Deutsch" });
  fireEvent.click(german);
  await act(() => vi.advanceTimersByTimeAsync(9000));
  expect(screen.queryByText(ENGLISH, SHOWN)).toBeNull();
  await act(() => vi.advanceTimersByTimeAsync(1100));

  expect(screen.getByText(ENGLISH, SHOWN).lang).toBe("en");
  expect(screen.getByText(GERMAN, SHOWN).lang).toBe("de");
  // Each sentence has its language, else a screen reader reads the German one with the English voice.
  const spoken = [...screen.getByRole("status").children];
  expect(
    spoken.map((line) => [line.getAttribute("lang"), line.textContent]),
  ).toEqual([
    ["en", ENGLISH],
    ["de", GERMAN],
  ]);
  expect(document.documentElement.lang).toBe("en");
  // Else the next start of the app would wait for the same texts.
  expect(readPreference("lang")).toBeNull();

  fireEvent.click(german);
  await screen.findByRole("group", { name: "Sprache" });
  expect(screen.queryByText(GERMAN, SHOWN)).toBeNull();
  expect(readPreference("lang")).toBe("de");
});
