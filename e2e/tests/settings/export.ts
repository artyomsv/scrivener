import type { Locator, Page, Route } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";
import { TESTED_CODE } from "../setup/setup.ts";

const ID = "00000000-0000-4000-8000-0000000000e1";
const CHECK = {
  id: "00000000-0000-4000-8000-000000000001",
  vaultId: "00000000-0000-4000-8000-000000000003",
  methodId: "00000000-0000-4000-8000-000000000002",
  purpose: "EXPORT",
  expiresAt: "1970-01-01T00:00:00Z",
};
const ERROR_ID = "00000000-0000-4000-8000-000000000000";

export const PAGE = "/settings/export";

const WORDS = {
  en: {
    warning: "The files are not encrypted.",
    prepare: "Prepare the export",
    code: "Vault code",
    confirm: "Confirm",
    download: "Download",
    colon: "part",
  },
  de: {
    warning: "Die Dateien sind nicht verschlüsselt.",
    prepare: "Export vorbereiten",
    code: "Tresorcode",
    confirm: "Bestätigen",
    download: "Herunterladen",
    colon: "Teil",
  },
} as const;
export type Language = keyof typeof WORDS;

async function refuse(route: Route, status: number, code: string) {
  await route.fulfill({
    status,
    contentType: "application/problem+json",
    body: JSON.stringify({ code, requestId: ERROR_ID }),
  });
}

/**
 * The answers for P26, with the shapes of part 03, section 11. exportService.spec.ts has the real service.
 */
export class FakeExport {
  documents = 28;
  appState: "OPEN" | "LOCKED" = "OPEN";
  /** "no": the service refuses to make one. "over": it does not know the list any more. */
  list: "good" | "no" | "over" = "good";
  isPartRunning = false;
  /** The service makes the list until this ends. */
  planWaits: Promise<unknown> = Promise.resolve();
  /** The check of each call that makes a list. */
  readonly exports: string[] = [];

  async start(page: Page): Promise<void> {
    const context = page.context();
    await context.route("**/api/public-config", async (route) => {
      const answer = await route.fetch();
      const facts = (await answer.json()) as object;
      const json = { ...facts, features: ["account-deletion"] };
      await route.fulfill({ response: answer, json });
    });
    await context.route("**/api/me", (route) =>
      route.fulfill({
        json: {
          appState: this.appState,
          roles: [],
          version: "TEST-0.0.1",
          loginMark: "TEST-mark-a",
        },
      }),
    );
    await context.route(/\/api\/changes(?:\?|$)/, (route) =>
      route.fulfill({
        json: {
          cursor: "TEST-1",
          reset: false,
          appState: this.appState,
          items: [],
        },
      }),
    );
    await context.route("**/api/documents/query", (route) =>
      route.fulfill({
        json: { items: [], total: this.documents, offset: 0, limit: 1 },
      }),
    );
    await context.route(/\/api\/uploads\?/, (route) =>
      route.fulfill({ json: { items: [], total: 0, offset: 0, limit: 1 } }),
    );
    await context.route("**/api/periods", (route) =>
      route.fulfill({ json: { items: [] } }),
    );
    await context.route("**/api/account", (route) =>
      route.fulfill({
        json: {
          language: "en",
          monthLimitMicros: 0,
          maxMonthLimitMicros: 0,
          state: "ACTIVE",
        },
      }),
    );
    await context.route("**/api/vault/lock", (route) => {
      this.appState = "LOCKED";
      return route.fulfill({ status: 204 });
    });
    await context.route("**/api/vault/checks", (route) =>
      route.fulfill({ status: 201, json: { ...CHECK, state: "STARTED" } }),
    );
    await context.route("**/api/vault/checks/*/unlock-key", (route) => {
      const wasLocked = this.appState === "LOCKED";
      this.appState = "OPEN";
      const state = wasLocked ? "USED" : "PASSED";
      return route.fulfill({ json: { ...CHECK, state } });
    });
    await this.#startExports(page);
  }

  async #startExports(page: Page): Promise<void> {
    const context = page.context();
    await context.route("**/api/exports", async (route) => {
      this.exports.push(await checkOf(route));
      await this.planWaits;
      if (this.list === "no") {
        await refuse(route, 500, "internal_error");
        return;
      }
      await route.fulfill({
        status: 201,
        json: {
          id: ID,
          parts: [
            { number: 1, approxBytes: 400_000 },
            { number: 2, approxBytes: 200_000 },
          ],
          // The page for the unlock does not name a list that is over.
          endsAt: "2999-01-01T17:05:00Z",
        },
      });
    });
    await context.route(/\/api\/exports\/[^/]+$/, async (route) => {
      if (this.list === "over") await refuse(route, 404, "not_found");
      else {
        await route.fulfill({ json: { partRunning: this.isPartRunning } });
      }
    });
    // The browser loads a part by itself, perhaps past these answers, and the real service does not know this
    // person. So here no download starts. exportService.spec.ts has the real ones.
    await context.addInitScript(() => {
      HTMLAnchorElement.prototype.click = () => undefined;
    });
  }
}

async function checkOf(route: Route): Promise<string> {
  return (await route.request().headerValue("X-Docvault-Check")) ?? "";
}

/**
 * React Aria reads out a button that starts or ends its work, with an element for the screen reader that
 * points at this button. It stays for 7 seconds, and axe finds it without a name when the button is gone.
 * The page needs the clock of Playwright, so that no test waits for it.
 */
export async function messagesAreGone(page: Page): Promise<void> {
  await page.clock.runFor(8_000);
  await expect(page.getByRole("log").getByRole("img")).toHaveCount(0);
}

export async function openExport(page: Page): Promise<void> {
  await page.goto(PAGE);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
}

export function prepareButton(page: Page, language: Language = "en"): Locator {
  return page.getByRole("button", {
    name: WORDS[language].prepare,
    exact: true,
  });
}

/** The warning stands on the page before anybody can press the button. */
export async function expectWarning(
  page: Page,
  language: Language = "en",
): Promise<void> {
  await expect(page.getByRole("main")).toContainText(WORDS[language].warning);
}

/** The dialog that asks for the vault code, with its field and its button. */
export function checkDialog(page: Page, language: Language = "en") {
  const words = WORDS[language];
  const dialog = page.getByRole("dialog");
  return {
    field: dialog.getByLabel(words.code, { exact: true }),
    confirm: dialog.getByRole("button", { name: words.confirm, exact: true }),
  };
}

/** The made code of the specification. The fake service takes each valid one. */
export async function confirmExport(
  page: Page,
  language: Language = "en",
): Promise<void> {
  const { field, confirm } = checkDialog(page, language);
  await field.fill(TESTED_CODE);
  await confirm.click();
}

/** The page with the two parts. */
export async function openParts(
  page: Page,
  language: Language = "en",
): Promise<void> {
  await openExport(page);
  await prepareButton(page, language).click();
  await confirmExport(page, language);
  await expect(partButton(page, 1, language)).toBeVisible();
}

/** The name of its button before the first download. */
export function partName(part: number, language: Language = "en"): string {
  const { download, colon } = WORDS[language];
  return `${download}: ${colon} ${String(part)}`;
}

export function partButton(
  page: Page,
  part: number,
  language: Language = "en",
): Locator {
  const name = partName(part, language);
  return page.getByRole("button", { name, exact: true });
}
