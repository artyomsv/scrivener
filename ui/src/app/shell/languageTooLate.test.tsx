import type { Messages } from "@lingui/core";
import { act, fireEvent, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { renderWithText } from "../../test/renderWithText";
import { readPreference } from "../preferences";
import { LanguageSwitch } from "./LanguageSwitch";

// The text in the page. The spoken lines hold the same words.
const SHOWN = { selector: "span" };
const ENGLISH = "The page cannot change the language now. Try it again.";

// The first file with the German texts comes when the test says so.
const late = vi.hoisted(() => {
  let come = (): void => undefined;
  const file = new Promise<{ messages: Messages }>((resolve) => {
    come = () => {
      resolve({ messages: {} });
    };
  });
  return {
    file,
    come: () => {
      come();
    },
  };
});

vi.mock("../../i18n/locales/de.po", () => late.file);

afterEach(() => {
  vi.useRealTimers();
});

it("keeps its language when the texts come after the page has said that they are not there", async () => {
  await renderWithText(
    <LiveRegions>
      <LanguageSwitch />
    </LiveRegions>,
    "en",
  );
  vi.useFakeTimers({ shouldAdvanceTime: true });
  fireEvent.click(screen.getByRole("button", { name: "Deutsch" }));
  await act(() => vi.advanceTimersByTimeAsync(10_100));
  screen.getByText(ENGLISH, SHOWN);

  late.come();
  // The texts of the pages come after the first file. Without this wait the test would look too early.
  await act(() => vi.dynamicImportSettled());
  await act(() => vi.advanceTimersByTimeAsync(100));

  expect(document.documentElement.lang).toBe("en");
  screen.getByRole("group", { name: "Language" });
  screen.getByText(ENGLISH, SHOWN);
  expect(readPreference("lang")).toBeNull();
});
