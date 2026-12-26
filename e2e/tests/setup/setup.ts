import type { Locator, Page, Route } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

// The set-up is behind a flag, and the service does not have all of its paths yet (E10-09). So the
// tests turn on the flag in the browser, and VaultPaths answers with the shapes of part 03, section 9.

const VAULT = "00000000-0000-4000-8000-000000000003";
const METHOD = "00000000-0000-4000-8000-000000000002";
const CHECK = "00000000-0000-4000-8000-000000000001";
const DAY = "1970-01-01T00:00:00Z";
const UNLOCK_KEY_BYTES = 32;

/** GET /api/public-config also names the flag. All its other values stay as the service sends them. */
export async function turnOnSetup(page: Page): Promise<void> {
  await page.context().addInitScript(() => {
    const real = window.fetch.bind(window);
    window.fetch = async (input, init) => {
      const answer = await real(input, init);
      if (input !== "/api/public-config") return answer;
      const config = (await answer.json()) as { features: string[] };
      return Response.json({ ...config, features: ["setup-steps"] });
    };
  });
}

/** The browser "makes" the secret that counts from 0, so the code is the one of the reference. */
export async function useTestCode(page: Page): Promise<void> {
  await page.addInitScript(() => {
    const real = crypto.getRandomValues.bind(crypto);
    crypto.getRandomValues = (array) => {
      if (!(array instanceof Uint8Array) || array.length !== 20) {
        return real(array);
      }
      array.set(Array.from({ length: 20 }, (_, index) => index));
      return array;
    };
  });
}

/** One vault without a service, for all tabs of the test. */
export class VaultPaths {
  /** Method and path of each call that changes something. */
  readonly calls: string[] = [];
  #state: "NO_VAULT" | "SETUP";
  #hasMethod: boolean;

  /** With "isLeft", the user has left the page after the code was shown. */
  constructor(isLeft = false) {
    this.#state = isLeft ? "SETUP" : "NO_VAULT";
    this.#hasMethod = isLeft;
  }

  /** With "onlyCode", the service answers for the user and the vault itself. */
  async start(page: Page, onlyCode = false): Promise<void> {
    const context = page.context();
    if (!onlyCode) {
      await context.route("**/api/me", (route) =>
        route.fulfill({
          json: { appState: this.#state, roles: [], version: "TEST-0.0.1" },
        }),
      );
      await context.route("**/api/vault", (route) => this.#vault(route));
    }
    await context.route("**/api/vault/methods", (route) => {
      this.#note(route);
      this.#hasMethod = true;
      return route.fulfill({ status: 201, json: this.#method() });
    });
    await context.route("**/api/vault/checks", (route) => {
      this.#note(route);
      expect(route.request().postDataJSON()).toEqual({
        purpose: "ENROL_METHOD",
        methodKind: "VAULT_CODE",
        methodId: METHOD,
      });
      return route.fulfill({ status: 201, json: this.#check("STARTED") });
    });
    await context.route("**/api/vault/checks/*/unlock-key", (route) => {
      this.#note(route);
      const bytes = route.request().postDataBuffer()?.length;
      expect(bytes).toBe(UNLOCK_KEY_BYTES);
      return route.fulfill({ json: this.#check("USED") });
    });
  }

  #note(route: Route): void {
    const { pathname } = new URL(route.request().url());
    this.calls.push(`${route.request().method()} ${pathname}`);
  }

  #vault(route: Route): Promise<void> {
    if (route.request().method() === "POST") {
      this.#note(route);
      const body = route.request().postDataJSON() as { restart?: true };
      // A second vault needs the word of the user.
      expect(body).toEqual(this.#state === "SETUP" ? { restart: true } : {});
      this.#state = "SETUP";
      this.#hasMethod = false;
    }
    return route.fulfill({
      status: route.request().method() === "POST" ? 201 : 200,
      json: {
        id: VAULT,
        state: "SETUP",
        version: 1,
        methods: this.#hasMethod ? [this.#method()] : [],
      },
    });
  }

  #method() {
    return {
      id: METHOD,
      kind: "VAULT_CODE",
      state: "UNTESTED",
      createdAt: DAY,
    };
  }

  #check(state: string) {
    return {
      id: CHECK,
      vaultId: VAULT,
      methodId: METHOD,
      purpose: "ENROL_METHOD",
      expiresAt: DAY,
      state,
    };
  }
}

export const KEY_CALLS = [
  "POST /api/vault/checks",
  `PUT /api/vault/checks/${CHECK}/unlock-key`,
];

export function newCodeField(page: Page) {
  return page.getByLabel("New vault code", { exact: true });
}

/**
 * The pixels between the last text of the form and the bar with its button, as they stand in the window
 * now. Less than 0: the bar lies over the text.
 */
export function roomAboveBar(field: Locator): Promise<number> {
  return field.evaluate((input: HTMLInputElement) => {
    const [fields, bar] = input.form?.children ?? [];
    if (fields === undefined || bar === undefined) {
      throw new Error("The form has another build.");
    }
    const ends = [...fields.children].map(
      (part) => part.getBoundingClientRect().bottom,
    );
    return bar.getBoundingClientRect().top - Math.max(...ends);
  });
}

export function stepHeading(page: Page, name: string) {
  return page.getByRole("heading", { level: 2, name, exact: true });
}

export async function press(page: Page, name: string): Promise<void> {
  await page.getByRole("button", { name, exact: true }).click();
}

/** From the first step to the code. */
export async function showCode(page: Page): Promise<void> {
  await press(page, "I have read this");
  await press(page, "Show my vault code");
  await expect(newCodeField(page)).toBeVisible();
}
