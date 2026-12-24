import { I18nProvider } from "@lingui/react";
import type { ReactElement, ReactNode } from "react";
import { I18nProvider as AriaI18nProvider } from "react-aria-components";
import { i18n } from "./i18n";
import { useLanguage } from "./useLanguage";

export interface LanguageProviderProps {
  children: ReactNode;
}

/** Else React Aria speaks the language of the browser, for example "2 options available". */
function AriaLanguage({ children }: LanguageProviderProps): ReactElement {
  return <AriaI18nProvider locale={useLanguage()}>{children}</AriaI18nProvider>;
}

/** The language of our texts and of the texts in React Aria. */
export function LanguageProvider({
  children,
}: LanguageProviderProps): ReactElement {
  return (
    <I18nProvider i18n={i18n}>
      <AriaLanguage>{children}</AriaLanguage>
    </I18nProvider>
  );
}
