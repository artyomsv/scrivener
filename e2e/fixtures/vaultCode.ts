import type { Locator, Page, TestInfo } from "@playwright/test";
import {
  holdersOfKey,
  isShown,
  placesOfCode,
  watchRequests,
} from "./codeSearch.ts";
import { hideCodes, isCode } from "./codeText.ts";
import { expect, test as base } from "./listeners.ts";

// Enters a vault code (part 10, section 10.1; part 11, section 7.4). The page makes the code, and only
// the memory of the test keeps it. A test with a code takes its "test" from here.

/** At once like a password app, from the clipboard, or key by key. */
export const WAYS = ["password app", "paste", "typing"] as const;
export type Way = (typeof WAYS)[number];

/** One group of a code on a sheet. */
const GROUP = /(?<![0-9A-Z])[0-9A-HJKMNP-TV-Z]{4}(?![0-9A-Z])/g;

const GROUPS = 9;

/** Not "fill": its line in a log shows the value. */
async function put(field: Locator, text: string): Promise<void> {
  await expect(field).toBeEditable();
  await field.evaluate((element, value) => {
    if (
      element instanceof HTMLInputElement ||
      element instanceof HTMLTextAreaElement
    ) {
      element.value = value;
    }
    element.dispatchEvent(new Event("input", { bubbles: true }));
    element.dispatchEvent(new Event("change", { bubbles: true }));
  }, text);
}

/** Copies in a second tab, as from another program. */
async function paste(page: Page, field: Locator, text: string): Promise<void> {
  const other = await page.context().newPage();
  await other.setContent('<textarea aria-label="TEST copy"></textarea>');
  const source = other.getByRole("textbox", { name: "TEST copy" });
  await put(source, text);
  await source.press("ControlOrMeta+a");
  await source.press("ControlOrMeta+c");
  await other.close();
  await page.bringToFront();
  await field.press("ControlOrMeta+v");
}

/** Which of the codes and keys that the page showed, for example 0 for the first and -1 for the newest. */
type Which = number;

const NEWEST: Which = -1;

/** The code of a test. No function gives it away, so a test cannot print it. */
export class VaultCode {
  readonly #page: Page;
  readonly #requests: string[];
  readonly #codes = new Set<string>();
  #code: string | undefined;

  constructor(page: Page) {
    this.#page = page;
    this.#requests = watchRequests(page);
  }

  /** Knows the codes and keys of an earlier test of this worker too. */
  takeFrom(earlier: VaultCode): void {
    for (const code of earlier.#codes) this.#codes.add(code);
    this.#code = earlier.#code;
  }

  /** Takes the new code from the field that shows it. */
  async readFrom(field: Locator): Promise<void> {
    let text = "";
    await expect
      .poll(async () => {
        text = await field.inputValue();
        return isCode(text) && !this.#codes.has(text);
      })
      .toBe(true);
    this.#code = text;
    this.#codes.add(text);
    // A search that finds nothing must first find the code in the place where it is.
    if (!(await this.places()).includes("field")) {
      throw new Error("The search does not find the vault code in its field.");
    }
  }

  /** Takes a new recovery key from its sheet. No field ever holds it. */
  async readSheet(sheet: Locator): Promise<void> {
    let text = "";
    await expect
      .poll(async () => {
        const groups = (await sheet.allInnerTexts()).join(" ");
        // The name of the app and the year stand before the 9 groups.
        text = (groups.match(GROUP) ?? []).slice(-GROUPS).join("-");
        return isCode(text) && !this.#codes.has(text);
      })
      .toBe(true);
    this.#code = text;
    this.#codes.add(text);
    if (!(await this.isShown())) {
      throw new Error("The search does not find the key on its sheet.");
    }
  }

  /** True if the page still has the newest code or key as a text. */
  async isShown(): Promise<boolean> {
    return this.#code !== undefined && isShown(this.#page, this.#code);
  }

  async enter(field: Locator, way: Way, which = NEWEST): Promise<void> {
    const code = [...this.#codes].at(which);
    if (code === undefined) throw new Error("No page showed a vault code yet.");
    await expect(field).toHaveValue("");
    if (way === "password app") await put(field, code);
    else if (way === "paste") await paste(this.#page, field, code);
    else {
      await field.focus();
      await this.#page.keyboard.type(code);
    }
    await expect
      .poll(async () => (await field.inputValue()) === code)
      .toBe(true);
  }

  /** Types or pastes the key into the 9 fields. "fields" finds all of them. */
  async enterKey(
    fields: Locator,
    way: Exclude<Way, "password app">,
    which = NEWEST,
  ) {
    const code = [...this.#codes].at(which);
    if (code === undefined) throw new Error("No page showed a key yet.");
    await expect(fields).toHaveCount(GROUPS);
    if (way === "paste") await paste(this.#page, fields.first(), code);
    else {
      await fields.first().focus();
      await this.#page.keyboard.type(code);
    }
    // True or false, because the message of a red "expect" would hold the key.
    await expect
      .poll(async () => {
        const groups = await fields.evaluateAll((all: HTMLInputElement[]) =>
          all.map(({ value }) => value),
        );
        return groups.join("-") === code;
      })
      .toBe(true);
  }

  /** One unlock: the names of its requests that hold the unlock key. */
  async keyRequestsOf(unlock: () => Promise<void>): Promise<string[]> {
    const before = this.#requests.length;
    await unlock();
    return holdersOfKey(this.#requests.slice(before));
  }

  /** The text without the codes of this test, also without a piece of one. */
  hideIn(text: string): string {
    return hideCodes(text, this.#codes);
  }

  /** The names of all places that hold a code of this test now. */
  async places(): Promise<string[]> {
    const found: string[] = [];
    for (const code of this.#codes) {
      found.push(...(await placesOfCode(this.#page, this.#requests, code)));
    }
    return [...new Set(found)].sort();
  }
}

/** The message of a red "expect" can hold the text of the page, and an error can hold its cause. */
function hideInError(error: object, vaultCode: VaultCode): void {
  for (const [key, value] of Object.entries(error) as [string, unknown][]) {
    if (typeof value === "string") {
      Object.assign(error, { [key]: vaultCode.hideIn(value) });
    } else if (typeof value === "object" && value !== null) {
      hideInError(value, vaultCode);
    }
  }
}

export interface OfTheVaultCode {
  vaultCode: VaultCode;
}

/** The fixture. Its test must have no trace and no picture. */
export async function keepVaultCode(
  { page }: { page: Page },
  use: (vaultCode: VaultCode) => Promise<void>,
  testInfo: TestInfo,
): Promise<void> {
  const vaultCode = new VaultCode(page);
  await use(vaultCode);
  for (const error of testInfo.errors) hideInError(error, vaultCode);
  const places = await vaultCode.places();
  // After a red test, Playwright writes the texts of the page into a file. The page can also show a code
  // that this test has not read yet, or in a moment.
  if (!page.isClosed()) await page.goto("about:blank");
  if (places.length === 0) return;
  throw new Error(`The vault code stayed in: ${places.join(", ")}`);
}

export const test = base.extend<OfTheVaultCode>({
  // A trace holds each typed text, and a picture shows the code. ci/component-page.sh proves with
  // planted faults that no log and no report of these tests holds one.
  trace: "off",
  screenshot: "off",
  video: "off",

  vaultCode: keepVaultCode,
});

export { expect } from "./listeners.ts";
