import type { BrowserContext, Locator, Page, Route } from "@playwright/test";
import { expect, expectRefusal } from "../../fixtures/listeners.ts";

// The answers for the list of P05, with the shapes of part 03, section 10. documentService.spec.ts uses the
// real service.

const DAY = "1970-01-10T12:00:00Z";
/** The bytes of each original of this file. */
export const ORIGINAL = "%PDF-1.4 TEST original";

export interface TestDocument {
  id: string;
  version: number;
  createdAt: string;
  uploadId?: string;
  name?: string;
  mediaType?: string;
  sizeBytes?: number;
  readingState?: string;
  contentDamaged?: true;
  oldKeyMissing?: true;
}

export function idOf(count: number): string {
  return `00000000-0000-4000-8000-${String(count).padStart(12, "0")}`;
}

export function paper(
  count: number,
  name: string,
  part: Partial<TestDocument> = {},
): TestDocument {
  return {
    id: idOf(count),
    uploadId: idOf(1000 + count),
    version: 1,
    name,
    mediaType: "application/pdf",
    sizeBytes: ORIGINAL.length,
    readingState: "READ",
    createdAt: DAY,
    ...part,
  };
}

/** A record that does not open has only these fields (part 03, section 10). */
export function unreadable(
  count: number,
  mark: "contentDamaged" | "oldKeyMissing",
): TestDocument {
  const bare = { id: idOf(count), version: 1, createdAt: DAY };
  return mark === "contentDamaged"
    ? { ...bare, contentDamaged: true }
    : { ...bare, oldKeyMissing: true };
}

export function upload(count: number, name: string, readingState: string) {
  return {
    id: idOf(2000 + count),
    version: 1,
    documentIds: [],
    createdAt: DAY,
    name,
    readingState,
  };
}

function problem(route: Route, status: number, code: string): Promise<void> {
  return route.fulfill({
    status,
    contentType: "application/problem+json",
    body: JSON.stringify({ code }),
  });
}

/** The documents of one open vault. */
export class ListService {
  /** Newest first. */
  documents: TestDocument[] = [
    paper(3, "TEST-Lohnausweis"),
    paper(2, "TEST-Zinsausweis", { readingState: "READING" }),
    paper(1, "TEST-Brief", { readingState: "STORED" }),
  ];
  /** The uploads that are not read yet. */
  work: object[] = [];
  /** Undefined: as many as there are. More says that a page was short. */
  total: number | undefined;
  /** "error": the list answers 500. "late": it answers only after `ready`. */
  way: "ready" | "error" | "late" = "ready";
  ready = Promise.withResolvers<undefined>();
  /** The body of each query and of each change, in the order of the calls. */
  readonly queries: { offset: number; limit: number }[] = [];
  readonly changes: { id: string; version: number; name: string }[] = [];
  /** The address and the headers of each call for an original. */
  readonly downloads: string[] = [];

  async #query(route: Route): Promise<void> {
    const query = route.request().postDataJSON() as {
      offset: number;
      limit: number;
    };
    this.queries.push(query);
    if (this.way === "late") await this.ready.promise;
    if (this.way === "error") {
      // As the service: its answer has the number that the person gives to the operator.
      return route.fulfill({
        status: 500,
        contentType: "application/problem+json",
        body: JSON.stringify({ code: "internal_error", requestId: idOf(0) }),
      });
    }
    const { offset, limit } = query;
    return route.fulfill({
      json: {
        items: this.documents.slice(offset, offset + limit),
        total: this.total ?? this.documents.length,
        offset,
        limit,
      },
    });
  }

  /** As the service: the version of the person must be the one of the record. */
  #change(route: Route): Promise<void> {
    const id = /\/api\/documents\/([^/]+)$/.exec(route.request().url())?.[1];
    const { version, name } = route.request().postDataJSON() as {
      version: number;
      name: string;
    };
    this.changes.push({ id: id ?? "", version, name });
    const found = this.documents.find((each) => each.id === id);
    if (found === undefined) return problem(route, 404, "not_found");
    if (found.version !== version) {
      return problem(route, 409, "version_conflict");
    }
    found.version += 1;
    found.name = name;
    return route.fulfill({ json: found });
  }

  #content(route: Route): Promise<void> {
    const request = route.request();
    this.downloads.push(
      [
        decodeURIComponent(request.url()),
        ...Object.values(request.headers()),
      ].join("\n"),
    );
    return route.fulfill({
      body: ORIGINAL,
      // As the service: no header holds the name.
      headers: {
        "Content-Type": "application/octet-stream",
        "Content-Disposition": "attachment",
      },
    });
  }

  /** Somebody else gives a new name, in another window or on another device. */
  renameElsewhere(count: number, name: string): void {
    const found = this.documents.find(({ id }) => id === idOf(count));
    if (found === undefined) throw new Error("No such document");
    found.version += 1;
    found.name = name;
  }

  uploads(): object {
    return {
      items: this.work,
      total: this.work.length,
      offset: 0,
      limit: 200,
    };
  }

  async start(context: BrowserContext): Promise<void> {
    await context.route("**/api/documents/query", (route) =>
      this.#query(route),
    );
    await context.route(/\/api\/documents\/[^/]+$/, (route) =>
      route.request().method() === "PATCH"
        ? this.#change(route)
        : route.fallback(),
    );
    // Also with a query, so a name in the address is seen and not sent to the real service.
    await context.route(/\/api\/documents\/[^/]+\/content(?:\?|$)/, (route) =>
      this.#content(route),
    );
  }
}

/** The browser writes one line for each refused call. */
export function expectRefusedList(page: Page): void {
  expectRefusal(page, { path: /^\/api\/documents\/query$/, status: 500 });
}

export function expectConflict(page: Page): void {
  expectRefusal(page, { path: /^\/api\/documents\/[^/]+$/, status: 409 });
}

/** The table of a desktop. Each row without the one of the head. */
export function documentRows(page: Page): Locator {
  return page
    .getByRole("table", { name: /^(Documents|Dokumente), / })
    .getByRole("row")
    .filter({ has: page.getByRole("rowheader") });
}

/** Opens the menu of one document and presses one entry. */
export async function chooseAction(
  page: Page,
  name: string,
  entry: string | RegExp,
): Promise<void> {
  const button = (words: string) =>
    page.getByRole("button", { name: `${words} ${name}`, exact: true });
  await button("Actions for").or(button("Aktionen für")).click();
  await page.getByRole("menuitem", { name: entry }).click();
}

/** The side panel for the name, with the focus in its field. */
export async function openRename(page: Page, name: string): Promise<Locator> {
  await chooseAction(page, name, /^(Rename|Umbenennen)$/);
  const panel = page.getByRole("complementary");
  await expect(panel.getByRole("textbox", { name: /^Name/ })).toBeFocused();
  return panel;
}

/** The bytes of a file that the browser saved. */
export async function savedBytes(
  page: Page,
  act: () => Promise<void>,
): Promise<{ name: string; address: string; content: string }> {
  const waiting = page.waitForEvent("download");
  await act();
  const download = await waiting;
  const stream = await download.createReadStream();
  const parts: Buffer[] = [];
  for await (const part of stream) parts.push(part as Buffer);
  return {
    name: download.suggestedFilename(),
    address: download.url(),
    content: Buffer.concat(parts).toString("latin1"),
  };
}
