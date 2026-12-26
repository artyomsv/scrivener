import { expect, test } from "../../fixtures/listeners.ts";
import { target } from "../../target.ts";

// The app has no login page yet. So these tests go from the start page to the address that the app
// will use, and they log in nobody.

const FORMS = [
  { locale: "en-GB", user: "Username", password: "Password", send: "Sign In" },
  {
    locale: "de-CH",
    user: "Benutzername",
    password: "Passwort",
    send: "Anmelden",
  },
] as const;

function loginAddress(): string {
  const address = new URL(
    "/realms/docvault/protocol/openid-connect/auth",
    target.loginUrl,
  );
  address.search = new URLSearchParams({
    client_id: "docvault-web",
    response_type: "code",
    scope: "openid",
    state: "TEST-state",
    redirect_uri: new URL("/api/auth/callback", target.baseUrl).href,
    code_challenge: "TEST-challenge-".padEnd(43, "0"),
    code_challenge_method: "S256",
  }).toString();
  return address.href;
}

for (const { locale, user, password, send } of FORMS) {
  test.describe(() => {
    test.use({ locale });

    test(
      `Keycloak shows its login form: ${locale}`,
      { tag: ["@pr", "@NFR-64", "@NFR-65"] },
      async ({ page }) => {
        await page.goto("/");
        await page.goto(loginAddress());
        await expect(
          page.getByRole("textbox", { name: user, exact: true }),
        ).toBeEditable();
        await expect(
          page.getByLabel(password, { exact: true }),
        ).toHaveAttribute("type", "password");
        await expect(
          page.getByRole("button", { name: send, exact: true }),
        ).toBeEnabled();
        expect(new URL(page.url()).origin).toBe(
          new URL(target.loginUrl).origin,
        );
      },
    );
  });
}

// The browser wants the other language each time, so only the choice in the app can decide.
const CHOICES = [
  { browser: "de-CH", choice: "English", logIn: "Log in", form: FORMS[0] },
  { browser: "en-GB", choice: "Deutsch", logIn: "Anmelden", form: FORMS[1] },
] as const;

for (const { browser, choice, logIn, form } of CHOICES) {
  test.describe(() => {
    test.use({ locale: browser });

    test(
      `the login form has the language of the app: ${choice}`,
      { tag: ["@pr", "@FR-01", "@NFR-64"] },
      async ({ page }) => {
        await page.goto("/welcome");
        await page.getByRole("button", { name: choice }).click();
        await page.getByRole("link", { name: logIn, exact: true }).click();
        const user = page.getByRole("textbox", {
          name: form.user,
          exact: true,
        });
        await expect(user).toBeEditable();
        // The next page of the same login keeps the language.
        await page
          .getByRole("button", { name: form.send, exact: true })
          .click();
        await expect(user).toHaveAttribute("aria-invalid", "true");
        expect(new URL(page.url()).origin).toBe(
          new URL(target.loginUrl).origin,
        );
      },
    );
  });
}
