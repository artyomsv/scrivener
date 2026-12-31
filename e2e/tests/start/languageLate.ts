import type { Page, Route } from "@playwright/test";
import { expect, expectRefusal } from "../../fixtures/listeners.ts";

// The texts of the other language do not come (part 08, section 17).

export const PROBLEM = {
  en: "The page cannot change the language now. Try it again.",
  de: "Die Seite kann die Sprache jetzt nicht wechseln. Versuchen Sie es noch einmal.",
};

export type Language = keyof typeof PROBLEM;

const NAMES = { en: "English", de: "Deutsch" };

const TEXTS = {
  en: /\/assets\/en[^/]*\.js$/,
  de: /\/assets\/de[^/]*\.js$/,
};

export const textsOf = (language: Language) => TEXTS[language];

export const buttonOf = (page: Page, language: Language) =>
  page.getByRole("button", { name: NAMES[language], exact: true });

/** Only the first file with the texts gets this answer. The app then asks for another one. */
export async function catchFirstFile(
  page: Page,
  language: Language,
  answer: (route: Route) => Promise<void>,
): Promise<void> {
  let first: string | undefined;
  await page.route(textsOf(language), async (route) => {
    const { pathname } = new URL(route.request().url());
    first ??= pathname;
    await (pathname === first ? answer(route) : route.continue());
  });
}

export async function breakFirstFile(
  page: Page,
  language: Language,
): Promise<void> {
  expectRefusal(page, { path: textsOf(language), status: 404 });
  await catchFirstFile(page, language, (route) =>
    route.fulfill({ status: 404 }),
  );
}

/** The switch stands in the footer of the start page, and in the header of each other page before the login. */
export async function expectTheProblem(
  page: Page,
  place: "contentinfo" | "banner",
): Promise<void> {
  const text = page
    .getByRole(place)
    .getByRole("paragraph")
    .filter({ hasText: PROBLEM.en });
  await expect(text).toBeVisible();
  await expect(text).toContainText(PROBLEM.de);
  // X7 has its own text, and never at the same time (section 14.7).
  const startHelp = page.getByRole("heading", {
    name: "The app does not load.",
    includeHidden: true,
  });
  await expect(startHelp).toHaveCount(0);
}
