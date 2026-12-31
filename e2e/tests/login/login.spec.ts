import {
  codeField,
  codeOf,
  expect,
  expectPage,
  expectSignedIn,
  me,
  passwordField,
  sendCode,
  sendPassword,
  setUpSecondFactor,
  signIn,
  test,
} from "../../fixtures/login.ts";
import { wrongCode } from "../../fixtures/oneTimeCode.ts";

// The first part of the main path. Each of these tests changes a login, so each has its own user.

const TAGS = { tag: ["@pr", "@FR-01", "@FR-12", "@NFR-16"] };

test(
  "the first login sets up the second factor, and the next one asks for it",
  TAGS,
  async ({ page, makeUser }) => {
    const user = await makeUser("is missing");
    await sendPassword(page, user);
    await setUpSecondFactor(page, user);
    await expectSignedIn(page, user);
    expect((await me(page)).appState).toBe("NO_VAULT");

    await page.goto("/api/auth/logout");
    await sendPassword(page, user);
    await expect(codeField(page)).toBeEditable();
  },
);

test(
  "password and one-time code open the app, and the logout ends it",
  TAGS,
  async ({ page, makeUser }) => {
    const user = await makeUser("is set up");
    await page.goto("/");
    expect((await me(page)).appState).toBe("ANONYMOUS");
    await signIn(page, user);
    expect((await me(page)).appState).toBe("NO_VAULT");

    await page.goto("/api/auth/logout");
    await expectPage(page, "/welcome");
    expect((await me(page)).appState).toBe("ANONYMOUS");
    // The login at Keycloak is over too, so the next one starts with the password.
    await page.goto("/api/auth/login");
    await expect(passwordField(page)).toBeEditable();
  },
);

test(
  "a login without the right one-time code is refused",
  TAGS,
  async ({ page, makeUser }) => {
    const user = await makeUser("is set up");
    const now = Date.now() / 1000;
    for (const code of ["", wrongCode(user.key ?? "", now)]) {
      await sendPassword(page, user);
      await sendCode(page, code);
      await expect(codeField(page)).toHaveAttribute("aria-invalid", "true");
      await page.goto("/");
      expect((await me(page)).appState).toBe("ANONYMOUS");
      // The right password was not enough: the login starts again.
      await page.goto("/api/auth/login");
      await expect(passwordField(page)).toBeEditable();
    }
  },
);

test("a one-time code works only once", TAGS, async ({ page, makeUser }) => {
  const user = await makeUser("is set up");
  const code = codeOf(user);
  await sendPassword(page, user);
  await sendCode(page, code);
  await expectSignedIn(page, user);

  await page.goto("/api/auth/logout");
  await sendPassword(page, user);
  await sendCode(page, code);
  await expect(codeField(page)).toHaveAttribute("aria-invalid", "true");
});
