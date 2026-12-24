import { act, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { expect, it, vi } from "vitest";
import { renderWithText } from "../test/renderWithText";
import { switchLanguage } from "./switchLanguage";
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

it("changes the text and the attribute lang without a reload", async () => {
  await renderWithText(<Sample />, "de");
  const element = screen.getByText("Dokumente");
  expect(document.documentElement.lang).toBe("de");

  await act(() => switchLanguage("en"));

  expect(element.isConnected).toBe(true);
  expect(element.textContent).toBe("Documents");
  expect(document.documentElement.lang).toBe("en");
});
