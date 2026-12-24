export type Language = "de" | "en";

export const LANGUAGES: readonly Language[] = ["en", "de"];

export interface LanguageSources {
  /** The value of the account. Known only after the login. */
  account?: string | undefined;
  /** The value of docvault.lang. */
  stored?: string | null | undefined;
  /** The languages of the browser, the best one first, for example "de-CH". */
  browser: readonly string[];
}

/** Account, then storage, then browser, then German. An unknown language is passed over. */
export function chooseLanguage(sources: LanguageSources): Language {
  const wishes = [sources.account, sources.stored, ...sources.browser];
  for (const wish of wishes) {
    const language = LANGUAGES.find(
      (known) => known === wish?.split("-")[0]?.toLowerCase(),
    );
    if (language !== undefined) return language;
  }
  return "de";
}
