import { act, fireEvent, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, expect, it, vi } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { LanguageProvider } from "../../i18n/LanguageProvider";
import { renderWithText } from "../../test/renderWithText";
import { LanguageSwitch } from "./LanguageSwitch";

const ENGLISH = /The page cannot change the language now/;

// The first file with the German texts hangs.
vi.mock("../../i18n/locales/de.po", () => new Promise(() => undefined));

afterEach(() => {
  vi.useRealTimers();
});

const pageOf = (content: ReactElement): ReactElement => (
  <LiveRegions>
    <main>{content}</main>
  </LiveRegions>
);

it("says nothing after a login, and also not on the first page after the logout", async () => {
  const { rerender } = await renderWithText(pageOf(<LanguageSwitch />), "en");
  vi.useFakeTimers({ shouldAdvanceTime: true });
  fireEvent.click(screen.getByRole("button", { name: "Deutsch" }));
  await act(() => vi.advanceTimersByTimeAsync(5000));
  const loggedIn = pageOf(<p>TEST-logged-in</p>);
  rerender(<LanguageProvider>{loggedIn}</LanguageProvider>);
  await act(() => vi.advanceTimersByTimeAsync(5100));
  expect(document.body.textContent).not.toMatch(ENGLISH);

  rerender(<LanguageProvider>{pageOf(<LanguageSwitch />)}</LanguageProvider>);
  await act(() => vi.advanceTimersByTimeAsync(100));
  screen.getByRole("button", { name: "Deutsch" });
  expect(document.body.textContent).not.toMatch(ENGLISH);
});
