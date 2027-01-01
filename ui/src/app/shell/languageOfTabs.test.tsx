import { act, fireEvent, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { switchLanguage } from "../../i18n/switchLanguage";
import { renderWithText } from "../../test/renderWithText";
import { LanguageSwitch } from "./LanguageSwitch";

// The text in the page. The spoken lines hold the same words.
const SHOWN = { selector: "span" };

vi.mock(import("../../i18n/switchLanguage"), async (importOriginal) => ({
  ...(await importOriginal()),
  tryLanguage: () => Promise.resolve("failed" as const),
}));

it("says nothing about a language that came by another tab", async () => {
  await renderWithText(
    <LiveRegions>
      <LanguageSwitch />
    </LiveRegions>,
    "en",
  );
  const text = "The page cannot change the language now. Try it again.";
  fireEvent.click(screen.getByRole("button", { name: "Deutsch" }));
  await screen.findByText(text, SHOWN);
  await act(() => switchLanguage("de"));
  screen.getByRole("group", { name: "Sprache" });
  expect(screen.queryByText(text, SHOWN)).toBeNull();
});
