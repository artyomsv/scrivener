import type { Messages } from "@lingui/core";
import { i18n } from "./i18n";
import { type Language, LANGUAGES } from "./language";

/** Texts that come with their page, so that the start stays small (part 08, section 20). */
export type TextGroup = "unlock" | "setup" | "settings" | "documents";

type Load = () => Promise<{ messages: Messages }>;

type Catalogues = Record<Language, Record<"start" | TextGroup, Load>>;

// One chunk per language and group, so a browser loads only the texts that it shows.
const FIRST: Catalogues = {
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

// The same texts in a second file. Chromium keeps a failed import, so the same address never comes again.
const SECOND: Catalogues = {
  de: {
    start: () => import("./locales/de.po?lingui"),
    unlock: () => import("./locales/de/unlockTexts.po?lingui"),
    setup: () => import("./locales/de/setupTexts.po?lingui"),
    settings: () => import("./locales/de/settingsTexts.po?lingui"),
    documents: () => import("./locales/de/documentsTexts.po?lingui"),
  },
  en: {
    start: () => import("./locales/en.po?lingui"),
    unlock: () => import("./locales/en/unlockTexts.po?lingui"),
    setup: () => import("./locales/en/setupTexts.po?lingui"),
    settings: () => import("./locales/en/settingsTexts.po?lingui"),
    documents: () => import("./locales/en/documentsTexts.po?lingui"),
  },
};

/** How long somebody waits for a press. Then the page says that it did not work. */
const LIMIT_MILLISECONDS = 10_000;

/** What a new language needs. A group stays here after its page is gone. */
const wanted = new Set<"start" | TextGroup>(["start"]);

let lastCall = 0;

type Copy = "first" | "second";

const COPIES: Record<Copy, Catalogues> = { first: FIRST, second: SECOND };

/** The copy that the next try reads. A try that failed moves it away from the copy that it read. */
const copyNow: Record<Language, Copy> = { de: "first", en: "first" };

async function read(
  language: Language,
  groups: Iterable<"start" | TextGroup>,
): Promise<Messages> {
  const all: Messages = {};
  const catalogue = COPIES[copyNow[language]][language];
  // A set also gives the groups that come while the loop runs.
  for (const group of groups) {
    Object.assign(all, (await catalogue[group]()).messages);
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

/** The language of a press or of another tab that still waits for its texts. */
let waiting: { language: Language; isPress: boolean } | undefined;

/** "replaced": a later call has taken its place, so nobody waits for this one any more. */
export type SwitchResult = "done" | "replaced" | "failed";

/** The same for a press. When the texts do not come in time, the page keeps its language. */
export async function tryLanguage(
  language: Language,
  isPress = true,
): Promise<SwitchResult> {
  // Taken before the try starts: when it ends, another try can have changed the value.
  const copy = copyNow[language];
  const switched = switchLanguage(language);
  const call = lastCall;
  const mine = { language, isPress };
  waiting = mine;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const limit = new Promise<never>((_, reject) => {
    timer = setTimeout(() => {
      reject(new Error("The texts did not come in time"));
    }, LIMIT_MILLISECONDS);
  });
  try {
    await Promise.race([switched, limit]);
    return call === lastCall ? "done" : "replaced";
  } catch {
    // Two presses can read the same copy. Only one of them moves on, else the next press reads the bad copy again.
    if (copyNow[language] === copy) {
      copyNow[language] = copy === "first" ? "second" : "first";
    }
    if (call !== lastCall) return "replaced";
    // Texts that come later change nothing: the page has said that they are not there.
    lastCall += 1;
    return "failed";
  } finally {
    clearTimeout(timer);
    if (waiting === mine) waiting = undefined;
  }
}

/** Undefined: no language is loaded yet. */
const languageNow = (): Language | undefined =>
  LANGUAGES.find((language) => language === i18n.locale);

/**
 * For the choice of another tab. Its message can also be about the theme only. So it never takes the place of a
 * press here that still waits: else this press would end without a word.
 */
export async function followLanguage(language: Language): Promise<void> {
  if (language === waiting?.language) return;
  // After two quick presses in the other tab, the second message ends the wait of the first one.
  if (language === languageNow() && waiting?.isPress !== false) return;
  await tryLanguage(language, false);
}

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
