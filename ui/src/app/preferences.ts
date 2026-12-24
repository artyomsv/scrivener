// The only file that uses localStorage (part 08, section 2.2).

const LANGUAGE_KEY = "docvault.lang";

/** The stored text, or null. A browser can refuse the storage, and then nothing is stored. */
export function readLanguage(): string | null {
  try {
    return localStorage.getItem(LANGUAGE_KEY);
  } catch {
    return null;
  }
}

export function storeLanguage(language: string): void {
  try {
    localStorage.setItem(LANGUAGE_KEY, language);
  } catch {
    // The choice then holds only until the next load of the page.
  }
}
