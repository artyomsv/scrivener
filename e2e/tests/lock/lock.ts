import type { Locator, Page } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

export const ID = "00000000-0000-4000-8000-000000000000";

/** An open vault for all tabs of a test. No page of the app needs more of the service yet. */
export class OpenVault {
  /** The body of each lock call. */
  readonly locks: unknown[] = [];
  /** The next lock calls get an error. */
  isBroken = false;
  /** The next lock calls get no answer. */
  isLost = false;
  /** Each answer that tells the state of the vault waits for it. */
  questions: Promise<unknown> = Promise.resolve();
  /** The lock call waits for it. */
  answer: Promise<unknown> = Promise.resolve();
  /** The activity header of each poll. It must never be there. */
  readonly polls: (string | undefined)[] = [];
  /** How often the page said that a person is there. A call without the header of a click does not count. */
  activities = 0;
  /** More facts of GET /api/me, for example whose login it is. */
  facts: Readonly<Record<string, string>> = {};
  /** The answers have the time of the service. Without it, the page uses the clock of the device. */
  tellsTime = false;
  /** After its end, each answer says that the vault is locked, as the real service does. */
  locksAtEnd = false;
  /** Milliseconds that the clock of the service is ahead of the one of the test. */
  #ahead = 0;
  /** The next activity calls get no answer, and they move no end. */
  isActivityBroken = false;
  /** The service does its work, but no answer about the state of the vault reaches the page. */
  isAway = false;
  #appState = "OPEN";
  /** Undefined: each answer has a new end. */
  #fixed: { idleEndsAt: string; totalEndsAt: string } | undefined;

  /** Another device or the end of the time. The page hears it only from a poll. */
  end(): void {
    this.#appState = "LOCKED";
  }

  /** After an unlock. */
  open(): void {
    this.#appState = "OPEN";
  }

  /** The time goes on while the device sleeps. */
  pass(seconds: number): void {
    this.#ahead += seconds * 1000;
  }

  now(): number {
    return Date.now() + this.#ahead;
  }

  get idleEnd(): string | undefined {
    return this.#fixed?.idleEndsAt;
  }

  #state(): string {
    const isOver =
      this.locksAtEnd &&
      this.#fixed !== undefined &&
      Date.parse(this.#fixed.idleEndsAt) <= this.now();
    return isOver && this.#appState === "OPEN" ? "LOCKED" : this.#appState;
  }

  #headers(): Record<string, string> {
    return this.tellsTime ? { Date: new Date(this.now()).toUTCString() } : {};
  }

  #me(): object {
    return {
      ...this.facts,
      appState: this.#state(),
      roles: [],
      version: "TEST-0.0.1",
      ...this.#ends(),
    };
  }

  /** From now on the vault has these ends, until an action of the user or a new unlock. */
  endIn(idleSeconds: number, totalSeconds = 3600): void {
    // Read once: two reads can be 1 ms apart, and then the total end is no more the nearer one.
    const now = this.now();
    const at = (seconds: number) =>
      new Date(now + seconds * 1000).toISOString();
    this.#fixed = {
      idleEndsAt: at(Math.min(idleSeconds, totalSeconds)),
      totalEndsAt: at(totalSeconds),
    };
  }

  /** As the service does it: never after the total end, and no gain of up to 15 seconds. */
  #keepOpen(): void {
    if (this.#fixed === undefined) return;
    const { idleEndsAt, totalEndsAt } = this.#fixed;
    const next = Math.min(this.now() + 900_000, Date.parse(totalEndsAt));
    if (next - Date.parse(idleEndsAt) <= 15_000) return;
    this.#fixed = { idleEndsAt: new Date(next).toISOString(), totalEndsAt };
  }

  /** The browser drops this answer. */
  #lostIfAway(): Record<string, string> {
    return this.isAway ? { "X-Test": "lost" } : this.#headers();
  }

  #ends() {
    if (this.#state() !== "OPEN") return {};
    if (this.#fixed !== undefined) return this.#fixed;
    const inMinutes = (minutes: number) =>
      new Date(this.now() + minutes * 60_000).toISOString();
    return {
      idleEndsAt: inMinutes(15),
      totalEndsAt: inMinutes(60),
    };
  }

  async start(page: Page): Promise<void> {
    const context = page.context();
    // A real call without an answer would be a line in the console, so the browser makes this fault.
    await context.addInitScript(() => {
      const real = window.fetch.bind(window);
      window.fetch = async (input, init) => {
        const answer = await real(input, init);
        if (answer.headers.get("X-Test") === "lost")
          throw new TypeError("TEST");
        return answer;
      };
    });
    await context.route("**/api/me", async (route) => {
      await this.questions;
      await route.fulfill({
        headers: this.#lostIfAway(),
        json: this.#me(),
      });
    });
    await context.route(/\/api\/changes(?:\?|$)/, async (route) => {
      this.polls.push(route.request().headers()["x-docvault-activity"]);
      await this.questions;
      await route.fulfill({
        headers: this.#lostIfAway(),
        json: {
          cursor: "TEST-1",
          reset: false,
          appState: this.#state(),
          items: [],
          ...this.#ends(),
        },
      });
    });
    await context.route("**/api/vault/activity", async (route) => {
      const isAction =
        route.request().headers()["x-docvault-activity"] === "user";
      if (isAction) this.activities += 1;
      await this.questions;
      if (this.isActivityBroken) {
        await route.fulfill({ json: {}, headers: { "X-Test": "lost" } });
        return;
      }
      if (isAction) this.#keepOpen();
      await route.fulfill({
        headers: this.#lostIfAway(),
        json: this.#me(),
      });
    });
    await context.route("**/api/vault/lock", async (route) => {
      this.locks.push(route.request().postDataJSON());
      await this.answer;
      if (this.isBroken) {
        await route.fulfill({ status: 500, json: {} });
        return;
      }
      if (this.isLost) {
        await route.fulfill({ json: {}, headers: { "X-Test": "lost" } });
        return;
      }
      this.#appState = "LOCKED";
      await route.fulfill({ status: 204 });
    });
  }
}

/** D-LOCK-WARNING. The name is the heading of the idle end. */
export function warning(page: Page, name = "Your vault locks soon"): Locator {
  return page.getByRole("alertdialog", { name, exact: true });
}

/** The browser tells a page so when the person comes back to its tab. Then it asks the service at once. */
export async function comeBack(page: Page): Promise<void> {
  await page.evaluate(() => {
    document.dispatchEvent(new Event("visibilitychange"));
  });
}

export async function openDocument(page: Page): Promise<void> {
  await page.goto(`/documents/${ID}`);
  await expect(
    page.getByRole("heading", { level: 1, name: "Document" }),
  ).toBeVisible();
}

/**
 * The whole page: the side bar, the head, the content and the texts for a screen reader. A text for a
 * screen reader stays in the page for 7 seconds after it was spoken (MESSAGE_MS in LiveRegions.tsx).
 */
export async function expectNowhere(page: Page, text: string): Promise<void> {
  await expect
    .poll(() => page.evaluate(() => document.body.textContent), {
      timeout: 10_000,
    })
    .not.toContain(text);
}
