import { QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { forgetOpened, makeQueryClient } from "../../api/queryClient";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import { endPageLock } from "../../session/lockedPage";
import { clearPage } from "../../session/lockPage";
import { openPeriod } from "../../session/openPeriod";
import { dropPendingFiles } from "../../session/pendingFiles";
import { renderWithText } from "../../test/renderWithText";
import { watchConsole } from "../../test/watchConsole";
import { meQuery, publicConfigQuery } from "../startQueries";
import { DocumentsPage } from "./DocumentsPage";

const DAY = "1970-01-10T12:00:00Z";
const QUERY = "POST /api/documents/query";
const LIMITS = {
  fileBytes: 50_000_000,
  filePages: 200,
  filesPerUpload: 5,
  idleSeconds: 1,
  parallelUploads: 3,
  totalSeconds: 1,
  warningSeconds: 1,
};

function idOf(count: number): string {
  return `00000000-0000-4000-8000-${String(count).padStart(12, "0")}`;
}

function paper(count: number, part: object = {}): object {
  return {
    id: idOf(count),
    uploadId: idOf(1000 + count),
    version: 1,
    name: `TEST-${String(count)}`,
    mediaType: "application/pdf",
    sizeBytes: 13,
    readingState: "STORED",
    sharesUpload: false,
    createdAt: DAY,
    ...part,
  };
}

function page(items: object[], total = items.length, offset = 0): object {
  return { items, total, offset, limit: 50 };
}

type Answer = Response | object;

let answers: Record<string, Answer> = {};
/** Set: the list answers by the first row that the query asks for. It wins over `answers`. */
let listPages: Record<number, object> | undefined;
/** Method, path and JSON body of each call. */
let calls: [string, unknown][] = [];
let client = makeQueryClient();
let saved: { name: string; address: string }[] = [];
/** The address and each header of each call. */
let sent: string[] = [];
const makeUrl = vi.fn(() => `blob:TEST-${String(saved.length + 1)}`);
const revoked: string[] = [];

function refusal(code: string, status: number): Response {
  return new Response(JSON.stringify({ code }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
}

function bodiesOf(name: string): unknown[] {
  return calls.filter(([call]) => call === name).map(([, body]) => body);
}

beforeEach(() => {
  client = makeQueryClient();
  listPages = undefined;
  calls = [];
  saved = [];
  sent = [];
  makeUrl.mockClear();
  revoked.length = 0;
  answers = {
    "GET /api/me": {
      appState: "OPEN",
      roles: [],
      version: "TEST-0.0.1",
      loginMark: "TEST-mark",
    },
    "GET /api/public-config": {
      appName: "TEST",
      features: [],
      languages: ["en", "de"],
      limits: LIMITS,
      version: "TEST-0.0.1",
    },
    "GET /api/uploads?offset=0&limit=200": page([]),
    [QUERY]: page([paper(2), paper(1)]),
  };
  connectSession({ openPeriod });
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const name = `${init.method ?? "GET"} ${path}`;
    sent.push(
      path,
      ...[...new Headers(init.headers)].map((header) => header.join(": ")),
    );
    const body: unknown =
      typeof init.body === "string" ? JSON.parse(init.body) : undefined;
    calls.push([name, body]);
    const first = (body as { offset?: number } | undefined)?.offset ?? 0;
    const listed = name === QUERY ? listPages?.[first] : undefined;
    // Also for an address with a query that no answer names: the test must see what was sent.
    const answer =
      listed ?? answers[name] ?? answers[name.replace(/\?.*$/, "")];
    if (answer === undefined) return Promise.reject(new TypeError("TEST"));
    return Promise.resolve(
      answer instanceof Response ? answer.clone() : Response.json(answer),
    );
  });
  // jsdom has neither of them, and it follows no link.
  URL.createObjectURL = makeUrl;
  URL.revokeObjectURL = vi.fn((address: string) => {
    revoked.push(address);
  });
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(
    function click(this: HTMLAnchorElement) {
      saved.push({ name: this.download, address: this.href });
    },
  );
});

afterEach(() => {
  cleanup();
  dropPendingFiles();
  act(endPageLock);
});

async function show(language: Language = "en", path = "/documents") {
  await client.query(meQuery);
  await client.query(publicConfigQuery);
  const router = createMemoryRouter(
    [{ path: "/documents", element: <DocumentsPage /> }],
    { initialEntries: [path] },
  );
  await renderWithText(
    <QueryClientProvider client={client}>
      <LiveRegions>
        <RouterProvider router={router} useTransitions={false} />
      </LiveRegions>
    </QueryClientProvider>,
    language,
  );
  return router;
}

async function rows(): Promise<(string | null)[]> {
  const table = await screen.findByRole("table");
  return within(table)
    .getAllByRole("row")
    .slice(1)
    .map((row) => row.textContent);
}

function press(name: string | RegExp): void {
  fireEvent.click(screen.getByRole("button", { name }));
}

function choose(row: string, entry: string): void {
  press(`Actions for ${row}`);
  fireEvent.click(screen.getByRole("menuitem", { name: entry }));
}

/** Also while a side panel hides the table from a screen reader. */
function tableText(): string {
  return document.querySelector("table")?.textContent ?? "";
}

/** The button stands in the foot of the panel, outside of its form. */
function save(): void {
  const form = screen.getByRole("textbox", { name: /^Name/ }).closest("form");
  if (form === null) throw new Error("There is no form");
  fireEvent.submit(form);
}

function type(value: string): void {
  fireEvent.change(screen.getByRole("textbox", { name: /^Name/ }), {
    target: { value },
  });
}

it("shows the documents with name, state and time, newest first as the service gives them", async () => {
  await show();
  const [first, second] = await rows();
  expect(first).toMatch(/TEST-2Stored\. Not read yet10\.01\.1970, \d\d:00/);
  expect(second).toContain("TEST-1");
  expect(screen.getByRole("heading", { level: 2 }).textContent).toBe(
    "2 documents",
  );
  // The first form of the list: the default order and no filter (part 03, section 10).
  expect(bodiesOf(QUERY)).toEqual([{ offset: 0, limit: 50 }]);
  // Nothing that the app cannot do yet.
  expect(document.body.textContent).not.toMatch(/Filter|Sort/);
});

it("the list ends by total, not by a short page", async () => {
  // A page can have fewer items than its limit before the end: a document went while it was read.
  answers[QUERY] = page([paper(3), paper(2)], 51);
  const router = await show();
  await rows();
  expect(
    screen.getByRole("navigation", { name: "Pages" }).textContent,
  ).toContain("1 of 2");
  answers[QUERY] = page([paper(1)], 51, 50);
  press("Next");
  await waitFor(() => {
    expect(bodiesOf(QUERY).at(-1)).toEqual({ offset: 50, limit: 50 });
  });
  expect(await screen.findByText("TEST-1")).toBeTruthy();
  // Only the number of the page is in the address.
  expect(router.state.location.search).toBe("?page=2");
  expect(screen.getByRole("heading", { level: 2 }).textContent).toBe(
    "51 documents",
  );
});

it("a page without items is no empty vault while the total is not 0", async () => {
  answers[QUERY] = page([], 3);
  await show();
  expect(
    await screen.findByText("This page of the list has no documents."),
  ).toBeTruthy();
  expect(screen.queryByText("No documents yet.")).toBeNull();
});

it.each(["?page=0", "?page=-1", "?page=TEST", "?page=1.5"])(
  "takes %s for the first page",
  async (search) => {
    await show("en", `/documents${search}`);
    await rows();
    expect(bodiesOf(QUERY)).toEqual([{ offset: 0, limit: 50 }]);
  },
);

it.each([
  ["en", "No documents yet.", "Choose files"],
  ["de", "Noch keine Dokumente.", "Dateien wählen"],
] as const)(
  "an empty vault says so and offers the upload: %s",
  async (language, title, button) => {
    answers[QUERY] = page([]);
    await show(language);
    expect((await screen.findByRole("heading", { level: 2 })).textContent).toBe(
      title,
    );
    expect(screen.getByRole("button", { name: button })).toBeTruthy();
    expect(screen.queryByRole("table")).toBeNull();
  },
);

it.each([
  ["en", "The list cannot be shown."],
  ["de", "Die Liste kann nicht angezeigt werden."],
] as const)(
  "an error stands in the place of the list, and the upload stays: %s",
  async (language, title) => {
    answers[QUERY] = refusal("internal_error", 500);
    await show(language);
    expect(await screen.findByText(title)).toBeTruthy();
    answers[QUERY] = page([paper(1)]);
    press(language === "en" ? "Try again" : "Erneut versuchen");
    expect(await rows()).toHaveLength(1);
  },
);

it.each([
  [
    "en",
    "This document cannot be read. The other documents are not affected. Contact the operator.",
    "This file cannot be read. The other files are not affected. Contact the operator.",
    "This document cannot be read now. Nothing was deleted. Contact the operator.",
  ],
  [
    "de",
    "Dieses Dokument ist nicht lesbar. Die anderen Dokumente sind nicht betroffen. Wenden Sie sich an den Betreiber.",
    "Diese Datei ist nicht lesbar. Die anderen Dateien sind nicht betroffen. Wenden Sie sich an den Betreiber.",
    "Dieses Dokument kann im Moment nicht gelesen werden. Es wurde nichts gelöscht. Wenden Sie sich an den Betreiber.",
  ],
] as const)(
  "a damaged document, a damaged upload and a missing old key have their own texts, and their menu only deletes: %s",
  async (language, damaged, damagedFile, oldKey) => {
    const bare = {
      name: undefined,
      mediaType: undefined,
      sizeBytes: undefined,
    };
    const noFile = { ...bare, name: "TEST-kept", readingState: undefined };
    answers[QUERY] = page([
      paper(4, { ...bare, readingState: undefined, contentDamaged: true }),
      paper(3, { ...noFile, contentDamaged: true }),
      paper(2, { ...bare, readingState: undefined, oldKeyMissing: true }),
      paper(1),
    ]);
    await show(language);
    const [first, second, third] = await rows();
    expect(first).toContain(damaged);
    // Only the upload is damaged: the document keeps its name.
    expect(second).toContain("TEST-kept");
    expect(second).toContain(damagedFile);
    expect(third).toContain(oldKey);
    // Nobody may write over such a record, and its file does not come. It can only go
    // (DocumentsDelete.test.tsx).
    expect(
      within(screen.getByRole("table")).getAllByRole("button"),
    ).toHaveLength(4);
    press(`${language === "en" ? "Actions for" : "Aktionen für"} ${oldKey}`);
    expect(
      screen.getAllByRole("menuitem").map((entry) => entry.textContent),
    ).toEqual([language === "en" ? "Delete" : "Löschen"]);
  },
);

it("the file of a document with a virus is not offered", async () => {
  answers[QUERY] = page([paper(1, { readingState: "BLOCKED" })]);
  await show();
  await rows();
  press("Actions for TEST-1");
  expect(
    screen.getAllByRole("menuitem").map((entry) => entry.textContent),
  ).toEqual(["Rename", "Delete"]);
});

it("the line above the list counts the files in work and names them", async () => {
  const upload = (count: number, part: object) => ({
    id: idOf(count),
    version: 1,
    documentIds: [],
    createdAt: DAY,
    name: `TEST-file-${String(count)}`,
    ...part,
  });
  // The end comes from the total: the first page is short.
  answers["GET /api/uploads?offset=0&limit=200"] = page(
    [
      upload(1, { readingState: "READING" }),
      upload(2, { readingState: "STORED" }),
      upload(3, { readingState: "FAILED", problem: "file_damaged" }),
    ],
    6,
  );
  answers["GET /api/uploads?offset=3&limit=200"] = page(
    [
      upload(4, { readingState: "SPLIT_REVIEW" }),
      upload(5, { name: undefined, contentDamaged: true }),
      // On its way: the upload panel shows it.
      upload(6, { readingState: "RECEIVING" }),
    ],
    6,
    3,
  );
  await show();
  const line = await screen.findByText(
    "In work (5): 1 is read now, 1 waits, 1 failed, 1 needs your decision, 1 cannot be read",
  );
  const details = line.closest("details");
  if (details === null) throw new Error("The line does not open");
  details.open = true;
  const files = within(screen.getByRole("list", { name: "Files in work" }))
    .getAllByRole("listitem")
    .map((file) => file.textContent);
  expect(files).toHaveLength(5);
  expect(files[2]).toMatch(/^TEST-file-3 Reading failed: /);
  // The words of its button come last: a file that does not open can only be deleted.
  expect(files[4]).toBe(
    " This file cannot be read. The other files are not affected. Contact the operator.Delete",
  );
});

it("a new name is sent with the version that the person saw, and the list shows it at once", async () => {
  answers[`PATCH /api/documents/${idOf(1)}`] = paper(1, {
    version: 2,
    name: "TEST-new",
  });
  await show();
  await rows();
  choose("TEST-1", "Rename");
  type("  TEST-new ");
  save();
  await waitFor(() => {
    expect(screen.queryByRole("textbox")).toBeNull();
  });
  expect(bodiesOf(`PATCH /api/documents/${idOf(1)}`)).toEqual([
    { version: 1, name: "TEST-new" },
  ]);
  expect((await rows())[1]).toContain("TEST-new");
});

it.each([
  [
    "en",
    "This was changed in another window or on another device.",
    'The name is now "TEST-theirs".',
  ],
  [
    "de",
    "Das wurde in einem anderen Fenster oder auf einem anderen Gerät geändert.",
    "Der Name ist jetzt «TEST-theirs».",
  ],
] as const)(
  "T-DOC-06 after version_conflict the form shows the other name, keeps the typed one and asks again: %s",
  async (language, conflict, nameNow) => {
    const path = `PATCH /api/documents/${idOf(1)}`;
    answers[path] = refusal("version_conflict", 409);
    await show(language);
    await rows();
    press(language === "en" ? "Actions for TEST-1" : "Aktionen für TEST-1");
    fireEvent.click(
      screen.getByRole("menuitem", {
        name: language === "en" ? "Rename" : "Umbenennen",
      }),
    );
    type("TEST-mine");
    // Somebody else has given a name in the meantime.
    answers[QUERY] = page([
      paper(2),
      paper(1, { version: 5, name: "TEST-theirs" }),
    ]);
    save();
    expect(await screen.findByText(nameNow)).toBeTruthy();
    expect(screen.getAllByText(conflict).length).toBeGreaterThan(0);
    // Both names are on the page, and nothing was written over.
    const field = screen.getByRole<HTMLInputElement>("textbox", {
      name: /^Name/,
    });
    expect(field.value).toBe("TEST-mine");
    expect(tableText()).toContain("TEST-theirs");
    expect(tableText()).not.toContain("TEST-mine");

    answers[path] = paper(1, { version: 6, name: "TEST-mine" });
    save();
    await waitFor(() => {
      expect(screen.queryByRole("textbox")).toBeNull();
    });
    expect(bodiesOf(path)).toEqual([
      { version: 1, name: "TEST-mine" },
      { version: 5, name: "TEST-mine" },
    ]);
    expect((await rows())[1]).toContain("TEST-mine");
  },
);

it("a document that is gone after a conflict says so and writes nothing", async () => {
  const path = `PATCH /api/documents/${idOf(1)}`;
  answers[path] = refusal("version_conflict", 409);
  await show();
  await rows();
  choose("TEST-1", "Rename");
  type("TEST-mine");
  answers[QUERY] = page([paper(2)]);
  save();
  await waitFor(() => {
    expect(
      screen.getAllByText("This does not exist, or it was deleted.").length,
    ).toBeGreaterThan(0);
  });
  expect(bodiesOf(path)).toHaveLength(1);
});

const THEIRS = { version: 5, name: "TEST-theirs" };

it.each([
  [
    "an upload on another device moved it to the next page",
    "/documents",
    {
      0: page([paper(3), paper(2)], 51, 0),
      50: page([paper(1, THEIRS)], 51, 50),
    },
    [0, 50],
  ],
  [
    "a deletion on another device moved it to the page before",
    "/documents?page=2",
    { 0: page([paper(3), paper(1, THEIRS)], 50, 0), 50: page([], 50, 50) },
    [50, 0],
  ],
] as const)(
  "T-DOC-06 after version_conflict the document is found on another page of the list: %s",
  async (_title, address, pagesAfter, asked) => {
    const path = `PATCH /api/documents/${idOf(1)}`;
    answers[path] = refusal("version_conflict", 409);
    listPages = {
      0: page([paper(2), paper(1)], 51, 0),
      50: page([paper(1)], 51, 50),
    };
    await show("en", address);
    await rows();
    const before = bodiesOf(QUERY).length;
    choose("TEST-1", "Rename");
    type("TEST-mine");
    listPages = pagesAfter;
    save();
    // The document exists, so the form does not say that it is gone.
    expect(
      await screen.findByText('The name is now "TEST-theirs".'),
    ).toBeTruthy();
    expect(document.body.textContent).not.toContain(
      "This does not exist, or it was deleted.",
    );
    expect(bodiesOf(QUERY).slice(before)).toEqual(
      asked.map((offset) => ({ offset, limit: 50 })),
    );

    answers[path] = paper(1, { version: 6, name: "TEST-mine" });
    save();
    await waitFor(() => {
      expect(screen.queryByRole("textbox")).toBeNull();
    });
    expect(bodiesOf(path)).toEqual([
      { version: 1, name: "TEST-mine" },
      { version: 5, name: "TEST-mine" },
    ]);
  },
);

it("a document that no page of the list has after a conflict is gone, and each page was asked once", async () => {
  const path = `PATCH /api/documents/${idOf(2)}`;
  answers[path] = refusal("version_conflict", 409);
  listPages = {
    0: page([paper(1)], 101, 0),
    50: page([paper(2)], 101, 50),
    100: page([paper(3)], 101, 100),
  };
  await show("en", "/documents?page=2");
  await rows();
  const before = bodiesOf(QUERY).length;
  choose("TEST-2", "Rename");
  type("TEST-mine");
  // Somebody else has deleted it in the meantime.
  listPages = { ...listPages, 50: page([paper(5)], 101, 50) };
  save();
  await waitFor(() => {
    expect(
      screen.getAllByText("This does not exist, or it was deleted.").length,
    ).toBeGreaterThan(0);
  });
  // The page of the screen first, then the one before it, then the one after it.
  expect(bodiesOf(QUERY).slice(before)).toEqual(
    [50, 0, 100].map((offset) => ({ offset, limit: 50 })),
  );
  expect(bodiesOf(path)).toHaveLength(1);
});

it("NFR-67 another login closes the open form for a name, and nothing of the person before comes back", async () => {
  const path = `PATCH /api/documents/${idOf(1)}`;
  answers[QUERY] = page([paper(1, { name: "CANARY-of-a" })]);
  await show();
  await rows();
  choose("CANARY-of-a", "Rename");
  type("CANARY-typed");
  // Another person has unlocked in another tab, and this page stays (app/pageLockEvents.ts).
  answers[QUERY] = page([paper(2, { name: "TEST-of-b" })]);
  act(() => {
    clearPage(client, () => undefined);
  });
  await waitFor(() => {
    expect(tableText()).toContain("TEST-of-b");
  });
  // The chosen row was content of the person before: no form comes back with it.
  expect(screen.queryAllByRole("textbox")).toEqual([]);
  expect(
    [...document.querySelectorAll("input")].map(({ value }) => value).join(),
  ).not.toContain("CANARY");
  expect(document.body.textContent).not.toContain("CANARY");
  expect(bodiesOf(path)).toEqual([]);
});

it("NFR-67 the original is saved with its name, and no address, header or line of the console has the name", async () => {
  const lines = watchConsole();
  const path = `GET /api/documents/${idOf(1)}/content`;
  answers[QUERY] = page([paper(1, { name: "CANARY-name" })]);
  answers[path] = new Response("%PDF-1.4 TEST", {
    headers: { "Content-Type": "application/octet-stream" },
  });
  await show();
  await rows();
  choose("CANARY-name", "Download original");
  await waitFor(() => {
    expect(saved).toHaveLength(1);
  });
  // The browser gets the name only here, in the page.
  expect(saved[0]?.name).toBe("CANARY-name.pdf");
  expect(saved[0]?.address).toMatch(/^blob:TEST-/);
  expect(sent.join("\n")).not.toContain("CANARY");
  expect(lines.flat().map(String).join("\n")).not.toContain("CANARY");
  // A lock gives the address of the file back at once (T-UIX-03).
  act(() => {
    forgetOpened(client);
  });
  expect(revoked).toEqual([saved[0]?.address]);
});

it("an original that does not come says so, and nothing is saved", async () => {
  answers[`GET /api/documents/${idOf(1)}/content`] = refusal(
    "old_key_missing",
    409,
  );
  await show();
  await rows();
  choose("TEST-1", "Download original");
  expect(await screen.findByText("The original was not saved.")).toBeTruthy();
  expect(saved).toEqual([]);
  expect(makeUrl).not.toHaveBeenCalled();
});

it("NFR-67 a lock takes the list away from the page and from the memory", async () => {
  answers[QUERY] = page([paper(1, { name: "CANARY-name" })]);
  await show();
  expect((await rows())[0]).toContain("CANARY-name");
  // The service gives nothing after the lock.
  answers[QUERY] = refusal("vault_locked", 423);
  act(() => {
    forgetOpened(client);
  });
  expect(document.body.textContent).not.toContain("CANARY");
  const kept = client
    .getQueryCache()
    .getAll()
    .map(({ state }) => JSON.stringify(state.data));
  expect(kept.join("\n")).not.toContain("CANARY");
});
