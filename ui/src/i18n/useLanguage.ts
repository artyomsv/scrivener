import { useLingui } from "@lingui/react";
import { chooseLanguage, type Language } from "./language";

/** The current language. The component follows each switch. */
export function useLanguage(): Language {
  return chooseLanguage({ browser: [useLingui().i18n.locale] });
}
