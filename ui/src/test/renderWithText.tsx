import { render, type RenderResult } from "@testing-library/react";
import type { ReactElement } from "react";
import type { Language } from "../i18n/language";
import { LanguageProvider } from "../i18n/LanguageProvider";
import { switchLanguage } from "../i18n/switchLanguage";

/** Renders with the real texts of one language. */
export async function renderWithText(
  element: ReactElement,
  language: Language,
): Promise<RenderResult> {
  await switchLanguage(language);
  return render(<LanguageProvider>{element}</LanguageProvider>);
}
