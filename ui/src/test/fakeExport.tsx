import { act, fireEvent, screen } from "@testing-library/react";
import { vi } from "vitest";
import { loadShell } from "../app/shell/loadShell";
import type { Language } from "../i18n/language";
import {
  account,
  fake,
  flags,
  openApp,
  refusal,
  settle,
  startAccount,
} from "./fakeAccount";
import { confirmWith, VAULT_CODE } from "./fakeSetup";

// The page P26 with the answers of part 03, section 11. The service is a fake, and no file is loaded.

export const EXPORT = "00000000-0000-4000-8000-0000000000e1";
export const NEWER = "00000000-0000-4000-8000-0000000000e2";
export const PATH = "/settings/export";
export const PREPARE = "Prepare the export";
export const WARNING = "The files are not encrypted.";
const START = "POST /api/exports";
const CHECK = "POST /api/vault/checks";

/** The address and the attribute "download" of each link that the page gave to the browser. */
export const downloads: [string | null, string | null][] = [];
/** How often the page has asked about the list. */
export const questions = { count: 0 };

/** So far away that no test comes to it. */
export const ENDS_AT = "2999-01-01T04:00:00Z";

export function view(id = EXPORT, ...sizes: number[]): object {
  const bytes = sizes.length === 0 ? [400_000, 200_000] : sizes;
  return {
    id,
    parts: bytes.map((approxBytes, i) => ({ number: i + 1, approxBytes })),
    endsAt: ENDS_AT,
  };
}

export function documents(total: number): void {
  fake.answers["POST /api/documents/query"] = { items: [], total };
}

/** What the service says about a list. */
export function exportState(answer: object, id = EXPORT): void {
  fake.answers[`GET /api/exports/${id}`] = () => {
    questions.count += 1;
    return answer;
  };
}

/** For "beforeAll". */
export async function loadExport(): Promise<void> {
  await loadShell();
  await import("../app/export/export");
  await import("../app/unlock/unlock");
}

/** For "beforeEach". */
export function startFakeExport(): void {
  startAccount();
  flags("export", "account-deletion");
  account("OPEN");
  documents(3);
  fake.answers[START] = view();
  exportState({ partRunning: false });
  exportState({ partRunning: false }, NEWER);
  downloads.length = 0;
  questions.count = 0;
  vi.stubGlobal("scrollTo", vi.fn());
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    downloads.push([this.getAttribute("href"), this.getAttribute("download")]);
  });
}

/** The IDs of the checks of all exports that the page asked for. */
export function startedExports(): (string | null)[] {
  return fake.sent.filter(({ name }) => name === START).map((one) => one.check);
}

export function checks(): number {
  return fake.sent.filter(({ name }) => name === CHECK).length;
}

export function pageText(): string {
  return document.body.textContent;
}

export async function openExport(language: Language = "en") {
  return openApp(language, PATH);
}

/** Presses the button and confirms. */
export async function prepare(): Promise<void> {
  fireEvent.click(await screen.findByRole("button", { name: PREPARE }));
  await confirmWith(VAULT_CODE);
}

/** The page with the two parts. */
export async function openParts() {
  const router = await openExport();
  await prepare();
  await screen.findByRole("heading", { name: /together$/ });
  return router;
}

/** The text of each part in the list, without its number. */
export function rows(): string[] {
  return [...document.querySelectorAll('[data-pane="main"] ol > li > div')].map(
    (row) => row.textContent,
  );
}

export function partButton(words: string, part: number): HTMLElement {
  return screen.getByRole("button", { name: `${words}: part ${String(part)}` });
}

export async function load(part: number, words = "Download"): Promise<void> {
  fireEvent.click(partButton(words, part));
  await settle();
}

/** A query asks by itself after some time. No test waits for it. */
export async function askAgain(id = EXPORT): Promise<void> {
  await act(() =>
    fake.client.invalidateQueries({ queryKey: ["open", "export", id] }),
  );
  await settle();
}

export { refusal };
