import type { Messages } from "@lingui/core";
import { i18n } from "./i18n";
import type { Language } from "./language";

// One chunk per language, so a browser loads only the texts that it shows.
const CATALOGUES: Record<Language, () => Promise<{ messages: Messages }>> = {
  de: () => import("./locales/de.po"),
  en: () => import("./locales/en.po"),
};

let lastCall = 0;

/** Changes all texts and the attribute "lang" without a reload. The last call wins. */
export async function switchLanguage(language: Language): Promise<void> {
  const call = ++lastCall;
  const { messages } = await CATALOGUES[language]();
  if (call !== lastCall) return;
  i18n.loadAndActivate({ locale: language, messages });
  document.documentElement.lang = language;
}
