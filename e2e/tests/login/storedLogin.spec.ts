import { expect, expectSignedIn, me, test } from "../../fixtures/login.ts";

// Two tests with the same user: the first one logs in, and the second one only has the cookies. A second
// login would be red, because a one-time code works only once.

for (const visit of ["first", "second"]) {
  test(
    `the stored login opens the app: ${visit} test of a worker`,
    { tag: ["@pr", "@FR-01", "@FR-12"] },
    async ({ page, signedIn }, { workerIndex }) => {
      expect(signedIn.name).toContain(`-${String(workerIndex)}-`);
      await page.goto("/");
      // Firefox writes a warning if the page is left while it loads a file. A new user has no vault.
      await expect(page).toHaveURL(/\/setup$/);
      await expectSignedIn(page, signedIn);
      // A new user has no role.
      expect(await me(page)).toEqual({ appState: "NO_VAULT", roles: [] });
      // There is a login already, so nobody asks for a password.
      await page.goto("/api/auth/login");
      await expect(page).toHaveURL(/\/setup$/);
      await expectSignedIn(page, signedIn);
    },
  );
}
