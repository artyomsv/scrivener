import { act, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { useLocale } from "react-aria-components";
import { expect, it } from "vitest";
import { renderWithText } from "../test/renderWithText";
import { switchLanguage } from "./switchLanguage";

function Sample(): ReactElement {
  return <p>{useLocale().locale}</p>;
}

it("gives React Aria the language of the app and not of the browser", async () => {
  await renderWithText(<Sample />, "de");
  expect(screen.getByText("de")).toBeDefined();

  await act(() => switchLanguage("en"));

  expect(screen.getByText("en")).toBeDefined();
});
