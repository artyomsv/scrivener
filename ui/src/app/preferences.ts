// The only file in src that uses localStorage (part 08, section 2.2). public/theme.js reads the theme
// and the language once more, before this code is there.

const KEYS = {
  theme: "docvault.theme",
  lang: "docvault.lang",
  layout: "docvault.layout",
} as const;

export type Preference = keyof typeof KEYS;

export type Theme = "system" | "light" | "dark";

export const THEMES: readonly Theme[] = ["system", "light", "dark"];

/** The stored text, or null. A browser can refuse the storage, and then nothing is stored. */
export function readPreference(name: Preference): string | null {
  try {
    return localStorage.getItem(KEYS[name]);
  } catch {
    return null;
  }
}

export function storePreference(name: Preference, value: string): void {
  try {
    localStorage.setItem(KEYS[name], value);
  } catch {
    // The choice then holds only until the next load of the page.
  }
}

/** Without a stored choice, or with one that nobody knows, the system decides. */
export function readTheme(): Theme {
  const stored = readPreference("theme");
  return THEMES.find((theme) => theme === stored) ?? "system";
}

/** Shows and stores the theme. Without the attribute, tokens.css follows the system. */
export function switchTheme(theme: Theme): void {
  if (theme === "system") {
    document.documentElement.removeAttribute("data-theme");
  } else {
    document.documentElement.setAttribute("data-theme", theme);
  }
  storePreference("theme", theme);
}
