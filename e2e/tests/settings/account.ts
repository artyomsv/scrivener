import type { Page, Route } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

const DUE = "1970-01-08T12:00:00Z";
const ACTIVE = {
  language: "en",
  monthLimitMicros: 0,
  maxMonthLimitMicros: 0,
  state: "ACTIVE",
};
const PLANNED = {
  ...ACTIVE,
  state: "CLOSING",
  deletion: { state: "PLANNED", dueAt: DUE },
};
const RUNNING = {
  ...ACTIVE,
  state: "CLOSING",
  deletion: { state: "RUNNING", dueAt: DUE },
};

export type AccountState =
  /** The flag is off, as in each finished program. */
  | "off"
  | "ready"
  | "locked"
  | "no-vault"
  | "closing"
  | "running"
  | "error"
  /** The login has ended. */
  | "gone";

const APP_STATES: Readonly<Record<AccountState, string>> = {
  off: "OPEN",
  ready: "OPEN",
  locked: "LOCKED",
  "no-vault": "NO_VAULT",
  closing: "CLOSING",
  running: "CLOSING",
  error: "OPEN",
  gone: "ANONYMOUS",
};

async function refuse(route: Route, status: number, code: string) {
  await route.fulfill({
    status,
    contentType: "application/problem+json",
    body: JSON.stringify({
      code,
      requestId: "00000000-0000-4000-8000-000000000000",
    }),
  });
}

/**
 * The answers for P27, with the shapes of part 03, section 9. The flag is on only in these answers. The real
 * service does not start with it (part 09, section 12.1), so no test here deletes an account.
 */
export class FakeAccount {
  state: AccountState = "ready";
  /** The service finds the login too old. */
  isOldLogin = false;
  /** Another one: another person has logged in, in this browser. */
  loginMark = "TEST-mark-a";
  /** The methods of the calls that ask for the deletion or cancel it. */
  readonly asked: string[] = [];

  #view(): object {
    if (this.state === "closing") return PLANNED;
    return this.state === "running" ? RUNNING : ACTIVE;
  }

  async #answerDeletion(route: Route): Promise<void> {
    const method = route.request().method();
    this.asked.push(method);
    if (method === "POST" && this.isOldLogin) {
      await refuse(route, 403, "fresh_login_required");
      return;
    }
    this.state = method === "POST" ? "closing" : "locked";
    await route.fulfill({
      status: method === "POST" ? 202 : 200,
      json: this.#view(),
    });
  }

  async start(page: Page): Promise<void> {
    const context = page.context();
    await context.route("**/api/public-config", async (route) => {
      const answer = await route.fetch();
      const facts = (await answer.json()) as object;
      const features = this.state === "off" ? [] : ["account-deletion"];
      await route.fulfill({ response: answer, json: { ...facts, features } });
    });
    await context.route("**/api/me", (route) =>
      route.fulfill({
        json: {
          appState: APP_STATES[this.state],
          roles: [],
          version: "TEST-0.0.1",
          ...(this.state === "gone"
            ? {}
            : { loginMark: this.loginMark, email: "TEST-a@example.invalid" }),
        },
      }),
    );
    await context.route(/\/api\/changes(?:\?|$)/, (route) =>
      route.fulfill({
        json: {
          cursor: "TEST-1",
          reset: false,
          appState: APP_STATES[this.state],
          items: [],
        },
      }),
    );
    await context.route("**/api/account", async (route) => {
      if (this.state === "error") await refuse(route, 500, "internal_error");
      else await route.fulfill({ json: this.#view() });
    });
    await context.route("**/api/account/deletion", (route) =>
      this.#answerDeletion(route),
    );
  }
}

export async function openAccount(page: Page): Promise<void> {
  await page.goto("/settings/account");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
}

/** P01 in a tab that has sent a deletion, got no answer, and then lost its login. */
export async function openAfterLostDeletion(page: Page): Promise<void> {
  await page.evaluate(() => {
    sessionStorage.setItem("docvault.reason", "LOGIN_ENDED");
    const note = ["UNKNOWN", Date.now(), "TEST-mark"].join(" ");
    sessionStorage.setItem("docvault.deletion", note);
  });
  await page.goto("/welcome");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
}

/** As after the way over the login service: "ASKED" with a new login, "AWAY" without one. */
export async function comeBack(
  page: Page,
  step: "ASKED" | "AWAY",
): Promise<void> {
  await page.evaluate((word) => {
    sessionStorage.setItem("docvault.login", word);
  }, step);
  await page.reload();
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
}
