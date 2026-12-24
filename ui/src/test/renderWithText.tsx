import { I18nProvider } from "@lingui/react";
import { render, type RenderResult } from "@testing-library/react";
import type { ReactElement } from "react";
import { i18n } from "../i18n/i18n";
import type { Language } from "../i18n/language";
import { switchLanguage } from "../i18n/switchLanguage";

/** Renders with the real texts of one language. */
export async function renderWithText(
  element: ReactElement,
  language: Language,
): Promise<RenderResult> {
  await switchLanguage(language);
  return render(<I18nProvider i18n={i18n}>{element}</I18nProvider>);
}
