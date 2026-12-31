import type { Messages } from "@lingui/core";
import { i18n } from "./i18n";
import { type Language, LANGUAGES } from "./language";

/** Texts that come with their page, so that the start stays small (part 08, section 20). */
export type TextGroup = "unlock" | "setup" | "settings" | "documents";

type Load = () => Promise<{ messages: Messages }>;

// One chunk per language and group, so a browser loads only the texts that it shows.
const CATALOGUES: Record<Language, Record<"start" | TextGroup, Load>> = {
  de: {
    start: () => import("./locales/de.po"),
    unlock: () => import("./locales/de/unlockTexts.po"),
    setup: () => import("./locales/de/setupTexts.po"),
    settings: () => import("./locales/de/settingsTexts.po"),
    documents: () => import("./locales/de/documentsTexts.po"),
  },
  en: {
    start: () => import("./locales/en.po"),
    unlock: () => import("./locales/en/unlockTexts.po"),
    setup: () => import("./locales/en/setupTexts.po"),
    settings: () => import("./locales/en/settingsTexts.po"),
    documents: () => import("./locales/en/documentsTexts.po"),
  },
};

/** What a new language needs. A group stays here after its page is gone. */
const wanted = new Set<"start" | TextGroup>(["start"]);

let lastCall = 0;

async function read(
  language: Language,
  groups: Iterable<"start" | TextGroup>,
): Promise<Messages> {
  const all: Messages = {};
  // A set also gives the groups that come while the loop runs.
  for (const group of groups) {
    Object.assign(all, (await CATALOGUES[language][group]()).messages);
  }
  return all;
}

/** Changes all texts and the attribute "lang" without a reload. The last call wins. */
export async function switchLanguage(language: Language): Promise<void> {
  const call = ++lastCall;
  const messages = await read(language, wanted);
  if (call !== lastCall) return;
  i18n.loadAndActivate({ locale: language, messages });
  document.documentElement.lang = language;
}

/** Undefined: no language is loaded yet. */
const languageNow = (): Language | undefined =>
  LANGUAGES.find((language) => language === i18n.locale);

/** Adds the texts of a page in the language of now. A page shows its keys without them. */
export async function loadTexts(groups: readonly TextGroup[]): Promise<void> {
  for (const group of groups) wanted.add(group);
  let done: Language | undefined;
  // The language can change while the texts come.
  for (let now = languageNow(); now !== done; now = languageNow()) {
    if (now !== undefined) i18n.load(now, await read(now, groups));
    done = now;
  }
}
