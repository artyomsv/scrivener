import type { Cookie, Locator, Page } from "@playwright/test";
import { target } from "../target.ts";
import { expect, test as base } from "./listeners.ts";
import { oneTimeCode } from "./oneTimeCode.ts";
import { Users, type TestUser } from "./users.ts";

// Login with a second factor (part 11, section 7.3). A test with a user takes its "test" from here.

const APP = new URL(target.baseUrl).origin;

interface OfTheTest {
  /** An own user, for a test that changes a login or a second factor. */
  makeUser: Users["make"];
  /** The user of this worker. The browser of the test has the stored login cookies. */
  signedIn: TestUser;
}

interface StoredLogin {
  readonly user: TestUser;
  cookies: Cookie[];
}

interface OfTheWorker {
  users: Users;
  storedLogin: StoredLogin;
}

/** Without the query, because it can hold a code. */
function placeOf(page: Page): string {
  const { origin, pathname } = new URL(page.url());
  return `${origin === APP ? "app" : "login"} ${pathname}`;
}

/**
 * The page where a person stays. Only an open vault stays at "/". Everybody else goes on from there to
 * "/welcome", "/setup" or "/unlock" at once, and a browser can be faster than the test.
 */
export async function expectPage(
  page: Page,
  path: `/${string}`,
): Promise<void> {
  await expect.poll(() => placeOf(page)).toBe(`app ${path}`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
}

/** The start page of an open vault. The cookies are secret values of the user. */
export async function expectOpened(page: Page, user: TestUser): Promise<void> {
  await expectPage(page, "/");
  addCookies(user, await page.context().cookies());
}

/**
 * The app after a login. A user without a vault goes from the start page to the set-up at once, and a
 * browser can be faster than the test. The cookies are secret values of the user.
 */
export async function expectSignedIn(
  page: Page,
  user: TestUser,
): Promise<void> {
  await expect.poll(() => placeOf(page)).toMatch(/^app \/(?:setup)?$/);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  addCookies(user, await page.context().cookies());
}

function addCookies(user: TestUser, cookies: Cookie[]): void {
  user.secrets.add(
    // A shorter value is no secret, and it would be found everywhere.
    ...cookies
      .map(({ value }) => value.replaceAll('"', ""))
      .filter((value) => value.length >= 16),
  );
}

/** The log of a red "fill" shows the value. This log does not. */
async function enter(field: Locator, value: string): Promise<void> {
  await expect(field).toBeEditable();
  await field.evaluate((element: HTMLInputElement, text) => {
    element.value = text;
  }, value);
}

/** What the authenticator app of the user shows now. */
export function codeOf(user: TestUser, key = user.key): string {
  if (key === undefined) throw new Error("This user has no second factor yet.");
  const code = oneTimeCode(key, Date.now() / 1000);
  user.secrets.add(code);
  return code;
}

/** The words of the login pages (part 09, section 11.3). */
export const LOGIN_WORDS = {
  en: {
    user: "User name",
    password: "Password",
    code: "One-time code",
    logIn: "Log in",
    next: "Continue",
  },
  de: {
    user: "Benutzername",
    password: "Passwort",
    code: "Einmalcode",
    logIn: "Anmelden",
    next: "Weiter",
  },
} as const;

export type LoginLanguage = keyof typeof LOGIN_WORDS;

/** The form of the password, which is the first page of a login. */
export function passwordField(
  page: Page,
  language: LoginLanguage = "en",
): Locator {
  return page.getByLabel(LOGIN_WORDS[language].password, { exact: true });
}

/** The form that comes after the right password, and the set-up of the second factor. */
export function codeField(page: Page, language: LoginLanguage = "en"): Locator {
  const { code } = LOGIN_WORDS[language];
  return page.getByRole("textbox", { name: code, exact: true });
}

/**
 * The whole page of the login service, with its styles and scripts, before a test presses something. A test is
 * faster than a person: when it sends the form while the scripts still load, Firefox stops them and writes a
 * line for each. The login itself works without them.
 */
async function waitForWholePage(page: Page, part: Locator): Promise<void> {
  await expect(part).toBeVisible();
  await page.waitForLoadState("load");
}

/**
 * The login page, opened as a person does it. When a test opens the address of the login directly, nobody
 * pressed something in the app, and Firefox writes a warning about a "bounce tracker".
 */
export async function openLogin(
  page: Page,
  language: LoginLanguage = "en",
): Promise<void> {
  await page.goto("/");
  if (language === "de") {
    await page.getByRole("button", { name: "Deutsch", exact: true }).click();
  }
  const words = LOGIN_WORDS[language];
  await page.getByRole("link", { name: words.logIn, exact: true }).click();
  // The whole login page, with its styles, before a test presses something. Without this wait the form of
  // the password was red once in 20 runs in Chromium, with an error line about a style without a type. The
  // cause is not proven: 80 more runs without the wait did not show the line again.
  await waitForWholePage(
    page,
    page.getByRole("textbox", { name: words.user, exact: true }),
  );
}

export async function sendPassword(
  page: Page,
  user: TestUser,
  language: LoginLanguage = "en",
): Promise<void> {
  const words = LOGIN_WORDS[language];
  await openLogin(page, language);
  await enter(
    page.getByRole("textbox", { name: words.user, exact: true }),
    user.name,
  );
  await enter(passwordField(page, language), user.password);
  await page.getByRole("button", { name: words.logIn, exact: true }).click();
}

export async function sendCode(
  page: Page,
  code: string,
  language: LoginLanguage = "en",
): Promise<void> {
  await waitForWholePage(page, codeField(page, language));
  await enter(codeField(page, language), code);
  await page
    .getByRole("button", { name: LOGIN_WORDS[language].logIn, exact: true })
    .click();
}

/** With "de", the person chooses the language on the start page first. */
export async function signIn(
  page: Page,
  user: TestUser,
  language: LoginLanguage = "en",
): Promise<void> {
  await sendPassword(page, user, language);
  await sendCode(page, codeOf(user), language);
  await expectSignedIn(page, user);
}

/**
 * A second login of the same user. Keycloak takes each one-time code only once, and it takes the one of the
 * next 30 seconds early. "path" is where the app then leads the user.
 */
export async function signInAgain(
  page: Page,
  user: TestUser,
  path: `/${string}`,
): Promise<void> {
  if (user.key === undefined)
    throw new Error("This user has no second factor.");
  const code = oneTimeCode(user.key, Date.now() / 1000 + 30);
  user.secrets.add(code);
  await sendPassword(page, user);
  await sendCode(page, code);
  await expect.poll(() => placeOf(page)).toBe(`app ${path}`);
  addCookies(user, await page.context().cookies());
}

/** What the picture on the page holds for the authenticator app. No text of the page shows it. */
async function keyOfThePicture(send: Locator): Promise<string> {
  const key = await send.evaluate((button: HTMLButtonElement) => {
    const value = new FormData(button.form ?? undefined).get("totpSecret");
    return typeof value === "string" ? value : "";
  });
  if (key === "") throw new Error("The page has no key for a second factor.");
  return key;
}

/** The page that a new user sees after the right password. */
export async function setUpSecondFactor(
  page: Page,
  user: TestUser,
): Promise<void> {
  const send = page.getByRole("button", {
    name: LOGIN_WORDS.en.next,
    exact: true,
  });
  await waitForWholePage(page, send);
  const key = await keyOfThePicture(send);
  user.secrets.add(key);
  await enter(codeField(page), codeOf(user, key));
  await send.click();
}

interface Me {
  appState: string;
  roles: string[];
}

/** Who the app sees. Any page of the app must be open. */
export async function me(page: Page): Promise<Me> {
  return page.evaluate(async () => {
    const answer = await fetch("/api/me");
    const { appState, roles } = (await answer.json()) as Me;
    return { appState, roles };
  });
}

async function keep(page: Page, login: StoredLogin): Promise<void> {
  login.cookies = await page.context().cookies();
  addCookies(login.user, login.cookies);
}

export const test = base.extend<OfTheTest, OfTheWorker>({
  // A trace holds each cookie and each typed text, and a picture shows the key of the second factor.
  // ci/browser-set.sh proves with a planted fault that no report of these tests holds one.
  trace: "off",
  screenshot: "off",
  locale: "en-GB",

  users: [
    async ({}, use, { workerIndex }) => {
      const users = new Users(workerIndex);
      await use(users);
      await users.deleteAll();
    },
    { scope: "worker" },
  ],
  storedLogin: [
    async ({ users }, use) => {
      await use({ user: await users.make("is set up"), cookies: [] });
    },
    { scope: "worker" },
  ],
  makeUser: async ({ users }, use) => {
    await use((secondFactor) => users.make(secondFactor));
  },
  // Only the first test of a worker uses the forms, so the listeners also watch this login.
  signedIn: async ({ page, storedLogin }, use) => {
    if (storedLogin.cookies.length === 0) {
      await signIn(page, storedLogin.user);
    } else {
      await page.context().addCookies(storedLogin.cookies);
    }
    await keep(page, storedLogin);
    await use(storedLogin.user);
    // The app can renew the login during a test, and the old cookies then work no more.
    await keep(page, storedLogin);
  },
});

export { expect } from "./listeners.ts";
