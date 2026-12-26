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

/**
 * Saves and tests a recovery key without the pages of steps 4 to 6. The vault must be open. The bytes
 * count from 0, so nobody can use this key.
 */
export async function addRecoveryKey(page: Page): Promise<void> {
  await page.evaluate(async () => {
    async function send(
      method: string,
      path: string,
      type: string,
      body: BodyInit,
    ): Promise<string> {
      const answer = await fetch(path, {
        method,
        headers: {
          "Content-Type": type,
          "X-Docvault-Request": "1",
          "Idempotency-Key": crypto.randomUUID(),
        },
        body,
      });
      if (!answer.ok) {
        throw new Error(`${method} answers ${String(answer.status)}`);
      }
      const { id } = (await answer.json()) as { id: string };
      return id;
    }
    const post = (path: string, body: object) =>
      send("POST", path, "application/json", JSON.stringify(body));

    const methodKind = "RECOVERY_KEY";
    const methodId = await post("/api/vault/methods", { kind: methodKind });
    for (const purpose of ["ENROL_METHOD", "TEST_METHOD"]) {
      const check = { purpose, methodKind, methodId };
      const checkId = await post("/api/vault/checks", check);
      await send(
        "PUT",
        `/api/vault/checks/${checkId}/unlock-key`,
        "application/octet-stream",
        Uint8Array.from({ length: 32 }, (_, index) => index),
      );
    }
  });
}

export { expect } from "./listeners.ts";
