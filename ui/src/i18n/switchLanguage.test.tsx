import { act, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { expect, it, vi } from "vitest";
import { renderWithText } from "../test/renderWithText";
import { i18n } from "./i18n";
import { followLanguage, loadTexts, switchLanguage } from "./switchLanguage";
import { useText } from "./useText";

const english = vi.hoisted(() => {
  let open = (): void => undefined;
  const wait = new Promise<void>((resolve) => {
    open = resolve;
  });
  return { wait, open };
});

// The English texts come late, so that the second test can overtake them.
vi.mock("./locales/en.po", async (original) => {
  await english.wait;
  return original();
});

function Sample(): ReactElement {
  const text = useText();
  return <p>{text("nav.documents")}</p>;
}

it("lets the last call win when an older one ends later", async () => {
  const older = switchLanguage("en");
  await switchLanguage("de");
  english.open();
  await older;
  expect(document.documentElement.lang).toBe("de");
});

it("loads the texts of a page only when the page needs them", async () => {
  const key = "setup.privacy";
  await switchLanguage("de");
  expect(i18n._(key)).toBe(key);

  await loadTexts(["setup"]);
  expect(i18n._(key)).toBe("Datenschutz");
  // The other texts stay.
  expect(i18n._("nav.documents")).toBe("Dokumente");

  // The page is still there after a change of the language.
  await switchLanguage("en");
  expect(i18n._(key)).toBe("Privacy");
});

it("loads the texts again when the language changes in between", async () => {
  await switchLanguage("en");
  const texts = loadTexts(["unlock"]);
  await switchLanguage("de");
  await texts;
  expect(i18n._("unlock.title")).toBe("Tresor entsperren");
});

it("changes the text and the attribute lang without a reload", async () => {
  await renderWithText(<Sample />, "de");
  const element = screen.getByText("Dokumente");
  expect(document.documentElement.lang).toBe("de");

  await act(() => switchLanguage("en"));

  expect(element.isConnected).toBe(true);
  expect(element.textContent).toBe("Documents");
  expect(document.documentElement.lang).toBe("en");
});

it("follows the last of two quick presses in another tab", async () => {
  await switchLanguage("en");
  const first = followLanguage("de");
  await followLanguage("en");
  await first;
  expect(document.documentElement.lang).toBe("en");
});
