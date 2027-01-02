import {
  closeSync,
  ftruncateSync,
  mkdtempSync,
  openSync,
  rmSync,
  writeSync,
} from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import type { Locator, Page, Route } from "@playwright/test";
import { expect, expectRefusal } from "../../fixtures/listeners.ts";
import { ListService } from "./documentList.ts";

// The answers for the upload panel of P05, with the shapes of part 03. The limits come from the real
// GET /api/public-config.

const DAY = "1970-01-10T12:00:00Z";
const PDF = "%PDF-1.4 TEST";

/** What the service does with the content of a file. */
type Way =
  | "stored"
  /** No answer until the page is closed. */
  | "on its way"
  /** The content is there already: the answer of an earlier try got lost. */
  | "conflict"
  /** The announcement is refused with this code. */
  | "vault_full";

export interface TestFile {
  name: string;
  content: string;
}

export function pdf(name: string): TestFile {
  return { name, content: PDF };
}

/** The photo of an iPhone. */
export function heic(name: string): TestFile {
  return { name, content: "\0\0\0\u0018ftypheic" };
}

/** A file of this size without content. The page refuses it before it reads one byte. */
export interface LargeFile {
  name: string;
  bytes: number;
}

/**
 * The files on the disk for the time of "use", in the same order. A made file of more than 50 MB cannot go
 * to the browser in another way. They are not in the folder of the reports, because CI keeps it.
 */
export async function withFilesOnDisk(
  files: readonly (TestFile | LargeFile)[],
  use: (places: string[]) => Promise<void>,
): Promise<void> {
  const folder = mkdtempSync(path.join(tmpdir(), "TEST-upload-"));
  try {
    const places = files.map((each) => {
      const place = path.join(folder, each.name);
      const file = openSync(place, "w");
      if ("bytes" in each) ftruncateSync(file, each.bytes);
      else writeSync(file, Buffer.from(each.content, "latin1"));
      closeSync(file);
      return place;
    });
    await use(places);
  } finally {
    rmSync(folder, { recursive: true, force: true });
  }
}

function idOf(count: number): string {
  return `00000000-0000-4000-8000-${String(count).padStart(12, "0")}`;
}

/** An open vault with the two calls of an upload, and with its list of documents. */
export class UploadService {
  readonly list = new ListService();
  /** Of the login that the browser has now. */
  loginMark = "TEST-mark-a";
  /** By the name of the file. All others are stored. */
  readonly ways = new Map<string, Way>();
  /** The name in each announcement, in the order of the calls. */
  readonly announced: string[] = [];
  /** The name of the file of each content call, in the order of the calls. */
  readonly contents: string[] = [];
  /** How often the page has read one upload. */
  reads = 0;
  /** The IDs of the documents that the service made of each file of the panel. */
  madeOf: string[] = [];
  /** Set: the read of one upload waits for it. */
  readWaits: Promise<undefined> | undefined;
  /** "LOCKED" after a lock call. A test sets "OPEN" for an unlock. */
  appState = "OPEN";
  readonly #names = new Map<string, string>();
  /** The uploads that a person deleted. */
  readonly #removed = new Set<string>();

  #me() {
    return {
      appState: this.appState,
      roles: [],
      version: "TEST-0.0.1",
      loginMark: this.loginMark,
    };
  }

  #upload(id: string, readingState: string) {
    return { id, version: 1, documentIds: [], createdAt: DAY, readingState };
  }

  /** A file that this panel sent has version 1. */
  #removeStored(route: Route, id: string): Promise<void> {
    const { pathname, search } = new URL(route.request().url());
    this.list.removals.push(pathname + search);
    const isSeen =
      search === `?version=1&documents=${String(this.madeOf.length)}`;
    if (isSeen) {
      this.#names.delete(id);
      this.#removed.add(id);
    }
    return isSeen
      ? route.fulfill({ status: 204 })
      : route.fulfill({
          status: 409,
          contentType: "application/problem+json",
          body: JSON.stringify({ code: "version_conflict" }),
        });
  }

  #wayOf(address: string): { id: string; way: Way } {
    const id = /\/api\/uploads\/([^/?]+)/.exec(address)?.[1] ?? "";
    return { id, way: this.ways.get(this.#names.get(id) ?? "") ?? "stored" };
  }

  async start(page: Page): Promise<void> {
    const context = page.context();
    await context.route("**/api/me", (route) =>
      route.fulfill({ json: this.#me() }),
    );
    await context.route("**/api/vault/activity", (route) =>
      route.fulfill({ json: this.#me() }),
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
    await context.route("**/api/vault/lock", (route) => {
      this.appState = "LOCKED";
      return route.fulfill({ status: 204 });
    });
    await this.list.start(context);
    await context.route(/\/api\/uploads(?:\?|$)/, (route) => {
      if (route.request().method() === "GET") {
        return route.fulfill({ json: this.list.uploads() });
      }
      if (route.request().headers()["x-docvault-login"] !== this.loginMark) {
        return route.fulfill({
          status: 409,
          contentType: "application/problem+json",
          body: JSON.stringify({ code: "other_login" }),
        });
      }
      const { name } = route.request().postDataJSON() as { name: string };
      this.announced.push(name);
      const way = this.ways.get(name);
      if (way === "vault_full") {
        return route.fulfill({
          status: 422,
          contentType: "application/problem+json",
          body: JSON.stringify({ code: way }),
        });
      }
      const id = idOf(this.announced.length);
      this.#names.set(id, name);
      return route.fulfill({
        status: 201,
        json: this.#upload(id, "RECEIVING"),
      });
    });
    await context.route("**/api/uploads/*/content", (route) => {
      const { id, way } = this.#wayOf(route.request().url());
      this.contents.push(this.#names.get(id) ?? "");
      if (way === "on its way") return undefined;
      if (way === "conflict") {
        return route.fulfill({
          status: 409,
          contentType: "application/problem+json",
          body: JSON.stringify({ code: "state_conflict" }),
        });
      }
      return route.fulfill({ json: this.#upload(id, "STORED") });
    });
    await context.route("**/api/uploads/*", async (route) => {
      const { id } = this.#wayOf(route.request().url());
      if (route.request().method() === "DELETE") {
        return this.#names.has(id)
          ? this.#removeStored(route, id)
          : this.list.remove(route);
      }
      this.reads += 1;
      await this.readWaits;
      if (this.#removed.has(id)) {
        return route.fulfill({
          status: 404,
          contentType: "application/problem+json",
          body: JSON.stringify({ code: "not_found" }),
        });
      }
      // As the service: one upload alone has its name.
      const name = this.#names.get(id);
      return route.fulfill({
        json: {
          ...this.#upload(id, "STORED"),
          name,
          documentIds: this.madeOf,
        },
      });
    });
  }
}

/** The browser writes one line for each refused call. */
export function expectRefusedUpload(page: Page, status: 409 | 422): void {
  expectRefusal(page, {
    path:
      status === 409 ? /^\/api\/uploads\/[^/]+\/content$/ : /^\/api\/uploads$/,
    status,
  });
}

export async function openDocuments(page: Page): Promise<void> {
  await page.goto("/documents");
  await expect(
    page.getByRole("heading", { level: 1, name: /^(Documents|Dokumente)$/ }),
  ).toBeVisible();
}

/** The panel with the focus on its heading. */
export async function openPanel(page: Page): Promise<Locator> {
  await page
    .getByRole("button", { name: /^(Upload documents|Dokumente hochladen)$/ })
    .click();
  const panel = page.getByRole("complementary");
  await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();
  return panel;
}

/** Chooses with the button "Choose files". A string is the place of a file on the disk. */
export async function chooseFiles(
  page: Page,
  panel: Locator,
  files: readonly (TestFile | string)[],
): Promise<void> {
  const waiting = page.waitForEvent("filechooser");
  await panel
    .getByRole("button", { name: /^(Choose files|Dateien wählen)$/ })
    .click();
  const chooser = await waiting;
  const places = files.filter((file) => typeof file === "string");
  const made = files.filter((file) => typeof file !== "string");
  if (places.length > 0 && made.length > 0) {
    throw new Error("One choice has files of the disk or made files, not both");
  }
  await (places.length > 0
    ? chooser.setFiles(places)
    : chooser.setFiles(
        made.map(({ name, content }) => ({
          name,
          mimeType: "",
          buffer: Buffer.from(content, "latin1"),
        })),
      ));
  // The pointer would show a button in its state "hovered".
  await page.mouse.move(0, 0);
}

export function rowsOf(panel: Locator): Locator {
  return panel
    .getByRole("list", { name: /^(Chosen files|Gewählte Dateien)$/ })
    .getByRole("listitem");
}
