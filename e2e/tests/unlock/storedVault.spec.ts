import type { Page } from "@playwright/test";
import { expectPage, me } from "../../fixtures/login.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import { makeVault } from "../documents/newVault.ts";

// The vault of a worker (part 11, section 7.3). One worker runs the tests of a file in their order.

/** The vaults that the tests of this file had open, in the memory of the worker. */
const opened: string[] = [];

function vaultId(page: Page): Promise<string> {
  return page.evaluate(async () => {
    const answer = await fetch("/api/vault");
    return ((await answer.json()) as { id: string }).id;
  });
}

for (const turn of ["first", "second"] as const) {
  test(
    `each test opens the vault of its worker in a new browser: the ${turn} one`,
    { tag: ["@pr", "@no-repeat"] },
    async ({ page, openVault }) => {
      await page.goto("/");
      // Nothing of the test before is in this browser.
      await expectPage(page, "/welcome");
      await openVault(makeVault);
      expect((await me(page)).appState).toBe("OPEN");
      const id = await vaultId(page);
      expect(id).toMatch(/^[0-9a-f-]{36}$/);
      expect(opened).toEqual(turn === "first" ? [] : [id]);
      opened.push(id);
    },
  );
}
