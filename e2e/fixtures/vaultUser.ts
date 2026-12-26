import type { Page } from "@playwright/test";
import { test as withLogin } from "./login.ts";
import { keepVaultCode, type OfTheVaultCode } from "./vaultCode.ts";

// A user with a login and a vault, both in the real service. A test with a login and a code takes its
// "test" from here.

export const test = withLogin.extend<OfTheVaultCode>({
  vaultCode: async ({ page }, use, testInfo) => {
    try {
      await keepVaultCode({ page }, use, testInfo);
    } finally {
      // The service holds only 8 open vaults (L61), and the next test needs a place.
      await page.goto("/api/auth/logout");
    }
  },
});

/** The user locks the vault in another place, and this page does not know it. */
export async function lockInService(page: Page): Promise<void> {
  const status = await page.evaluate(async () => {
    const answer = await fetch("/api/vault/lock", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Docvault-Request": "1",
      },
      body: JSON.stringify({ scope: "THIS" }),
    });
    return answer.status;
  });
  if (status !== 204) throw new Error(`The lock answers ${String(status)}`);
}

export { expect } from "./listeners.ts";
