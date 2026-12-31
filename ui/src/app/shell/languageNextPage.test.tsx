import { act, fireEvent, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, expect, it, vi } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { LanguageProvider } from "../../i18n/LanguageProvider";
import { renderWithText } from "../../test/renderWithText";
import { LanguageSwitch } from "./LanguageSwitch";

const ENGLISH = "The page cannot change the language now. Try it again.";

// The first file with the German texts hangs.
vi.mock("../../i18n/locales/de.po", () => new Promise(() => undefined));

afterEach(() => {
  vi.useRealTimers();
});

/** A new name gives new buttons, as a new page does. */
const pageOf = (name: string): ReactElement => (
  <LiveRegions>
    <main key={name}>
      <LanguageSwitch />
    </main>
  </LiveRegions>
);

it("says it on the next page when the person has left the page of the press", async () => {
  const { rerender } = await renderWithText(pageOf("TEST-first"), "en");
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const pressed = screen.getByRole("button", { name: "Deutsch" });
  fireEvent.click(pressed);
  await act(() => vi.advanceTimersByTimeAsync(5000));
  rerender(<LanguageProvider>{pageOf("TEST-second")}</LanguageProvider>);
  expect(screen.getByRole("button", { name: "Deutsch" })).not.toBe(pressed);
  await act(() => vi.advanceTimersByTimeAsync(5100));

  // Without the text only a screen reader would know of it.
  expect(screen.getByRole("status").textContent).toContain(ENGLISH);
  expect(screen.getByText(ENGLISH, { selector: "main span" }).lang).toBe("en");
});
