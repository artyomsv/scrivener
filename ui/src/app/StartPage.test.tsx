import { expect, it } from "vitest";
import { i18n } from "../i18n/i18n";
import { LANGUAGES } from "../i18n/language";
import { renderWithText } from "../test/renderWithText";
import { StartPage } from "./StartPage";

it.each(LANGUAGES)("shows only the name of the app in %s", async (language) => {
  const { container } = await renderWithText(<StartPage />, language);
  const name = i18n._("app.name");
  expect(name).not.toBe("app.name");
  expect(container.textContent).toBe(name);
  expect(document.title).toBe(name);
});
