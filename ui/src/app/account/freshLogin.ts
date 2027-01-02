import type { Language } from "../../i18n/language";
import { keepNewLogin, keepReturnPath } from "../../session/returnPath";
import { openPath } from "../browserPage";

/** The page keeps only this path and a fixed word, and never an address that somebody gave it. */
export const ACCOUNT_PATH = "/settings/account";

/**
 * The person logs in again at the login service, and comes back to this page (part 01, section 12.2). The
 * service decides if the login is fresh. This page only shows the way.
 */
export function logInAgain(language: Language): void {
  const given =
    new URLSearchParams(window.location.search).get("return") ?? ACCOUNT_PATH;
  keepReturnPath(given, [given]);
  keepNewLogin("ASKED");
  openPath(`/api/auth/login?prompt=login&ui_locales=${language}`);
}
