import type { Page, Route } from "@playwright/test";
import { expect } from "./listeners.ts";

// P02 and P03 are behind flags, and the service does not have all of their paths yet (E10-09, E11-08).
// So the tests turn on the flags in the browser, and VaultPaths answers with the shapes of part 03,
// section 9.

const VAULT = "00000000-0000-4000-8000-000000000003";
const CODE_METHOD = "00000000-0000-4000-8000-000000000002";
/** Each new recovery key is a new method: the end of its ID is 101, 102 and so on. */
const KEY_METHOD = "00000000-0000-4000-8000-000000000";
const CHECK = "00000000-0000-4000-8000-000000000001";
const DAY = "1970-01-01T00:00:00Z";
const UNLOCK_KEY_BYTES = 32;

type Kind = "VAULT_CODE" | "RECOVERY_KEY";

interface Method {
  /** Only the one of a recovery key goes to the page. */
  number: number;
  id: string;
  state: "UNTESTED" | "ENROLLED" | "ACTIVE";
  /** The unlock key of the saved code or key. Another one has another unlock key. */
  key: string;
}

interface AskedCheck {
  purpose: string;
  methodKind: Kind;
  methodId?: string;
}

/** An answer that turnOnPages makes into a fault. */
export interface Fault {
  code: string;
  status: number;
  retryAfter?: number;
}

/**
 * GET /api/public-config also names the flags. All its other values stay as the service sends them. A
 * real answer with a fault would be a line in the console of Chromium, so a fault comes as a good answer
 * with the name "TEST-fault", and the browser makes the fault of it.
 */
export async function turnOnPages(page: Page): Promise<void> {
  await page.context().addInitScript(() => {
    const real = window.fetch.bind(window);
    window.fetch = async (input, init) => {
      const answer = await real(input, init);
      if (typeof input !== "string") return answer;
      if (input === "/api/public-config") {
        const config = (await answer.json()) as { features: string[] };
        const features = ["setup-steps", "unlock-page"];
        return Response.json({ ...config, features });
      }
      if (!/^\/api\/vault\/(?:checks|methods)/.test(input)) return answer;
      const body = (await answer.clone().json()) as { "TEST-fault"?: Fault };
      const fault = body["TEST-fault"];
      if (fault === undefined) return answer;
      const { status, code, retryAfter } = fault;
      const headers = new Headers({
        "Content-Type": "application/problem+json",
        ...(retryAfter === undefined
          ? {}
          : { "Retry-After": String(retryAfter) }),
      });
      return new Response(JSON.stringify({ code }), { status, headers });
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
  #state: "NO_VAULT" | "SETUP" | "LOCKED" | "OPEN";
  readonly #methods = new Map<Kind, Method>();
  #madeKeys = 0;
  #check: AskedCheck = { purpose: "", methodKind: "VAULT_CODE" };
  #isClosed = false;
  /** A check for the end of a saved recovery key has passed, and no call has used it. */
  #isConfirmed = false;
  #fault: Fault | undefined;
  #hold: Promise<void> | undefined;

  /** With "isLeft", the user has left the page after the code was shown. */
  constructor(isLeft = false) {
    this.#state = isLeft ? "SETUP" : "NO_VAULT";
    if (isLeft) this.#put("VAULT_CODE", "UNTESTED");
  }

  /** The user has saved a code and comes back for its test, or with a tested code. */
  save(state: "ENROLLED" | "ACTIVE" = "ENROLLED"): void {
    this.#state = "SETUP";
    this.#put("VAULT_CODE", state);
  }

  /** A new method in the place of the old one of its kind. */
  #put(kind: Kind, state: Method["state"]): void {
    if (kind === "RECOVERY_KEY") this.#madeKeys += 1;
    const id =
      kind === "VAULT_CODE"
        ? CODE_METHOD
        : KEY_METHOD + String(100 + this.#madeKeys);
    // No paper of an untested key exists, so the next key takes its number.
    const old = this.#methods.get(kind);
    const isOnPaper = old !== undefined && old.state !== "UNTESTED";
    const number = (old?.number ?? 1) + (isOnPaper ? 1 : 0);
    this.#methods.set(kind, { id, state, key: "", number });
  }

  /** The session of the vault ends in the set-up. */
  close(): void {
    this.#isClosed = true;
  }

  /** Another tab has tested the code. */
  pass(): void {
    this.save("ACTIVE");
  }

  get method(): string | undefined {
    return this.#methods.get("VAULT_CODE")?.state;
  }

  get recoveryKey(): string | undefined {
    return this.#methods.get("RECOVERY_KEY")?.state;
  }

  lock(): void {
    this.#state = "LOCKED";
  }

  /** The next unlock key or the next new method gets this answer. */
  refuseOnce(fault: Fault): void {
    this.#fault = fault;
  }

  /** The next unlock key waits for the end of this function. */
  hold(): () => void {
    let end = (): void => undefined;
    this.#hold = new Promise((resolve) => {
      end = resolve;
    });
    return end;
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
      await context.route(/\/api\/changes(?:\?|$)/, (route) =>
        route.fulfill({
          json: {
            cursor: "TEST-1",
            reset: false,
            appState: this.#state,
            items: [],
          },
        }),
      );
      await context.route("**/api/vault", (route) => this.#vault(route));
    }
    await context.route("**/api/vault/methods", (route) => {
      this.#note(route);
      return route.fulfill({ status: 201, json: this.#store(route) });
    });
    await context.route("**/api/vault/checks", (route) => {
      this.#note(route);
      const fault = this.#start(route);
      return route.fulfill({
        status: 201,
        json:
          fault === undefined
            ? this.#checkView("STARTED")
            : { "TEST-fault": fault },
      });
    });
    await context.route("**/api/vault/checks/*/unlock-key", async (route) => {
      this.#note(route);
      const key = route.request().postDataBuffer();
      expect(key?.length).toBe(UNLOCK_KEY_BYTES);
      await this.#hold;
      const fault = this.#takeFault();
      if (fault !== undefined) {
        await route.fulfill({ json: { "TEST-fault": fault } });
        return;
      }
      await route.fulfill({ json: this.#take(key?.toString("hex") ?? "") });
    });
  }

  /**
   * A second method of a kind must name the first one, and the end of a saved recovery key needs a fresh
   * check (part 03, section 9).
   */
  #store(route: Route): object {
    const { kind, ...others } = route.request().postDataJSON() as {
      kind: Kind;
    };
    const fault = this.#takeFault();
    if (fault !== undefined) return { "TEST-fault": fault };
    // The set-up never replaces a vault code: "Start again" makes a new vault.
    const old = kind === "RECOVERY_KEY" ? this.#methods.get(kind) : undefined;
    expect(others).toEqual(old === undefined ? {} : { replaces: old.id });
    if (old?.state === "ENROLLED") {
      const check = route.request().headers()["x-docvault-check"];
      if (!this.#isConfirmed || check !== CHECK) {
        return { "TEST-fault": { code: "fresh_check_required", status: 403 } };
      }
      this.#isConfirmed = false;
    }
    this.#put(kind, "UNTESTED");
    return this.#methodView(kind);
  }

  /** The page must ask for the check that fits the state of the method. */
  #start(route: Route): Fault | undefined {
    const asked = route.request().postDataJSON() as AskedCheck;
    const { methodKind } = asked;
    // The service looks at the vault before the method. Only an unlock opens it.
    if (this.#isClosed && asked.purpose !== "UNLOCK") {
      return { code: "vault_locked", status: 423 };
    }
    if (asked.purpose === "REPLACE_RECOVERY_KEY") {
      // No recovery key is tested yet, so only the vault code can confirm.
      expect(asked).toEqual({
        purpose: asked.purpose,
        methodKind: "VAULT_CODE",
      });
      this.#check = { purpose: asked.purpose, methodKind };
      return undefined;
    }
    const { id, state } = this.#methods.get(methodKind) ?? {};
    // Another tab has replaced this key.
    if (asked.methodId !== undefined && asked.methodId !== id) {
      return { code: "not_found", status: 404 };
    }
    const isUnlock = this.#state === "LOCKED" || state === "ACTIVE";
    const next = state === "UNTESTED" ? "ENROL_METHOD" : "TEST_METHOD";
    const purpose = isUnlock ? "UNLOCK" : next;
    expect(asked).toEqual({
      purpose,
      methodKind,
      ...(isUnlock ? {} : { methodId: id }),
    });
    this.#check = { purpose, methodKind };
    return undefined;
  }

  /** What the service does with the key of a check (part 01, section 9). */
  #take(key: string): object {
    const { purpose, methodKind } = this.#check;
    const method = this.#methods.get(methodKind);
    if (purpose === "REPLACE_RECOVERY_KEY") {
      this.#isConfirmed = true;
      return this.#checkView("PASSED");
    }
    if (purpose === "UNLOCK") {
      this.#isClosed = false;
      // An open vault without its recovery key stays in the set-up.
      if (this.#state === "LOCKED") this.#state = "OPEN";
    } else if (purpose === "ENROL_METHOD") {
      if (method !== undefined)
        Object.assign(method, { state: "ENROLLED", key });
    } else if (method?.key === key) {
      method.state = "ACTIVE";
      // With both, the vault is ready, and it is still open.
      if (methodKind === "RECOVERY_KEY") this.#state = "OPEN";
    } else {
      return { "TEST-fault": { code: "method_test_failed", status: 422 } };
    }
    return this.#checkView("USED");
  }

  #takeFault(): Fault | undefined {
    const fault = this.#fault;
    this.#fault = undefined;
    return fault;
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
      this.#isClosed = false;
      this.#methods.clear();
    }
    return route.fulfill({
      status: route.request().method() === "POST" ? 201 : 200,
      json: {
        id: VAULT,
        state: this.#state === "SETUP" ? "SETUP" : "ACTIVE",
        version: 1,
        methods: [...this.#methods.keys()].map((kind) =>
          this.#methodView(kind),
        ),
      },
    });
  }

  #methodView(kind: Kind) {
    const number = this.#methods.get(kind)?.number;
    return {
      ...(kind === "RECOVERY_KEY" ? { keyNumber: number } : {}),
      id: this.#methods.get(kind)?.id,
      kind,
      state: this.#methods.get(kind)?.state,
      createdAt: DAY,
    };
  }

  #checkView(state: string) {
    return {
      id: CHECK,
      vaultId: VAULT,
      methodId: this.#methods.get(this.#check.methodKind)?.id,
      purpose: this.#check.purpose,
      expiresAt: DAY,
      state,
    };
  }
}

export const KEY_CALLS = [
  "POST /api/vault/checks",
  `PUT /api/vault/checks/${CHECK}/unlock-key`,
];
