import type { Page } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

const CODE_ID = "00000000-0000-4000-8000-000000000002";
const KEY_ID = "00000000-0000-4000-8000-000000000005";
const DAY = "1970-01-10T12:00:00Z";

/** Both keys of the reference. */
const CODE = {
  id: CODE_ID,
  kind: "VAULT_CODE",
  state: "ACTIVE",
  createdAt: DAY,
  lastUsedAt: "1970-04-01T13:46:00Z",
};
const KEY = {
  id: KEY_ID,
  kind: "RECOVERY_KEY",
  state: "ACTIVE",
  createdAt: DAY,
};

type State =
  "ready" | "named" | "damaged" | "unfinished" | "one" | "locked" | "error";

const METHODS: Readonly<Record<Exclude<State, "error">, readonly object[]>> = {
  ready: [CODE, { ...KEY, keyNumber: 1 }],
  named: [
    { ...CODE, label: "TEST password app" },
    { ...KEY, keyNumber: 1, label: "TEST drawer" },
  ],
  damaged: [CODE, { ...KEY, contentDamaged: true }],
  unfinished: [
    CODE,
    {
      ...CODE,
      id: "00000000-0000-4000-8000-000000000006",
      state: "ENROLLED",
      lastUsedAt: undefined,
    },
    { ...KEY, keyNumber: 1 },
  ],
  one: [CODE],
  locked: [CODE, KEY],
};

/** The answers for P23, with the shapes of part 03, section 9.1. */
export class KeysVault {
  state: State = "ready";
  #hold: Promise<unknown> = Promise.resolve();

  /** The next answers wait for the end of this function. */
  hold(): () => void {
    const { promise, resolve } = Promise.withResolvers<undefined>();
    this.#hold = promise;
    return () => {
      resolve(undefined);
    };
  }

  #appState(): string {
    return this.state === "locked" ? "LOCKED" : "OPEN";
  }

  async start(page: Page): Promise<void> {
    const context = page.context();
    await context.route("**/api/me", (route) =>
      route.fulfill({
        json: {
          appState: this.#appState(),
          roles: [],
          version: "TEST-0.0.1",
        },
      }),
    );
    await context.route(/\/api\/changes(?:\?|$)/, (route) =>
      route.fulfill({
        json: {
          cursor: "TEST-1",
          reset: false,
          appState: this.#appState(),
          items: [],
        },
      }),
    );
    await context.route("**/api/vault", async (route) => {
      await this.#hold;
      const { state } = this;
      if (state === "error") {
        await route.fulfill({
          status: 500,
          contentType: "application/problem+json",
          body: JSON.stringify({
            code: "internal_error",
            requestId: "00000000-0000-4000-8000-000000000000",
          }),
        });
        return;
      }
      await route.fulfill({
        json: { state: "ACTIVE", version: 1, methods: METHODS[state] },
      });
    });
  }
}

export async function openKeys(page: Page): Promise<void> {
  await page.goto("/settings/keys");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
}
