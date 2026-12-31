import type { Cookie, Page } from "@playwright/test";
import { expectOpened, expectPage, test as withLogin } from "./login.ts";
import type { TestUser } from "./users.ts";
import {
  keepVaultCode,
  type OfTheVaultCode,
  type VaultCode,
} from "./vaultCode.ts";

// A user with a login and a vault, both in the real service. A test with a login and a code takes its
// "test" from here.

/** The vault of a worker (part 11, section 7.3). Its code and its key are only in the memory of the worker. */
interface StoredVault {
  readonly user: TestUser;
  readonly vaultCode: VaultCode;
  cookies: Cookie[];
}

type MakeVault = (
  page: Page,
  user: TestUser,
  vaultCode: VaultCode,
) => Promise<void>;

interface OfTheTest extends OfTheVaultCode {
  /**
   * Opens the vault of this worker: the first test makes it with "makeVault", and each other one unlocks it
   * in its new browser. The vault has no document, and a test leaves it so. After a red test, Playwright
   * starts a new worker, and this one makes a new vault.
   */
  openVault: (makeVault: MakeVault) => Promise<TestUser>;
}

interface OfTheWorker {
  /** At most one vault. */
  storedVaults: StoredVault[];
}

/** The vault code comes first in each set-up. */
const VAULT_CODE = 0;

async function unlockStored(
  page: Page,
  { user, cookies, vaultCode: stored }: StoredVault,
  vaultCode: VaultCode,
): Promise<void> {
  vaultCode.takeFrom(stored);
  await page.context().addCookies(cookies);
  await page.goto("/unlock");
  await vaultCode.enter(
    page.getByLabel("Vault code", { exact: true }),
    "password app",
    VAULT_CODE,
  );
  await page.getByRole("button", { name: "Unlock", exact: true }).click();
  await expectOpened(page, user);
}

export const test = withLogin.extend<OfTheTest, OfTheWorker>({
  storedVaults: [
    async ({}, use) => {
      await use([]);
    },
    { scope: "worker" },
  ],
  openVault: async ({ page, makeUser, vaultCode, storedVaults }, use) => {
    let opened: StoredVault | undefined;
    await use(async (makeVault) => {
      const [stored] = storedVaults;
      if (stored !== undefined) {
        opened = stored;
        await unlockStored(page, stored, vaultCode);
        return stored.user;
      }
      const user = await makeUser("is set up");
      await makeVault(page, user, vaultCode);
      opened = { user, vaultCode, cookies: [] };
      storedVaults.push(opened);
      return user;
    });
    if (opened === undefined) return;
    // The end of the login below would take the next test its login, so this ends only the vault. First the
    // last look for the code, because the page with it goes away here.
    const places = await vaultCode.places();
    await page.goto("/privacy");
    await lockInService(page);
    opened.cookies = await page.context().cookies();
    await page.context().clearCookies();
    if (places.length > 0) {
      throw new Error(`The vault code stayed in: ${places.join(", ")}`);
    }
  },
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
