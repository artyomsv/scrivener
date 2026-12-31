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
import { makeQueryClient } from "../../api/queryClient";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { Toasts } from "../../design/primitives/Toasts";
import { SECOND_PRESS_MILLISECONDS } from "../../features/documents/useSettled";
import type { Language } from "../../i18n/language";
import { endPageLock } from "../../session/lockedPage";
import { clearPage } from "../../session/lockPage";
import { openPeriod } from "../../session/openPeriod";
import { dropPendingFiles, sendFiles } from "../../session/pendingFiles";
import { contentCalls, fakeUploads } from "../../test/fakeUploads";
import { renderWithText } from "../../test/renderWithText";
import { meQuery, publicConfigQuery } from "../startQueries";
import { DocumentsPage } from "./DocumentsPage";

// D-DELETE on page P05 (part 08, section 14.6): what the dialog says, what it sends, and what the page does
// with each answer. DocumentsPage.test.tsx has the list itself.

const DAY = "1970-01-10T12:00:00Z";
const QUERY = "POST /api/documents/query";
const UPLOADS = "GET /api/uploads?offset=0&limit=200";
const BACKUPS =
  "Backups keep locked copies for max 35 days, or longer when the backup job stops.";
const LAST = `The file, its text and its values are deleted. ${BACKUPS}`;
const SHARED = `The document, its text and its values are deleted. ${BACKUPS}`;
const STAYS = "The original scan stays until its last document is deleted.";
const GOES =
  "This is the last document of the scan. The original scan is deleted too.";
const CHANGED =
  "This was changed in another window or on another device. Nothing was deleted.";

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
    readingState: "READ",
    sharesUpload: false,
    createdAt: DAY,
    ...part,
  };
}

/** A record that does not open has only these fields, and the word about its scan. */
function unopened(count: number, mark: object, part: object = {}): object {
  return {
    id: idOf(count),
    version: 1,
    createdAt: DAY,
    sharesUpload: false,
    ...mark,
    ...part,
  };
}

function upload(count: number, part: object = {}): object {
  return {
    id: idOf(2000 + count),
    version: 1,
    documentIds: [],
    createdAt: DAY,
    name: `TEST-file-${String(count)}.pdf`,
    readingState: "STORED",
    ...part,
  };
}

function page(items: object[], total = items.length, offset = 0): object {
  return { items, total, offset, limit: 50 };
}

function refusal(code: string, status: number): Response {
  return new Response(JSON.stringify({ code }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
}

const DONE = new Response(null, { status: 204 });

function removal(count: number, query: string): string {
  return `DELETE /api/documents/${idOf(count)}?${query}`;
}

type Answer = Response | object;

let answers: Record<string, Answer> = {};
/** An answer that a test gives later, or never. It wins over `answers`. */
type Held = (init: RequestInit) => Promise<Response>;
let held: Record<string, Held> = {};
/** Set: the list answers by the first row that the query asks for. It wins over `answers`. */
let listPages: Record<number, object> | undefined;
/** Method and address of each call, with its query. */
let calls: string[] = [];
let client = makeQueryClient();

function sentRemovals(): string[] {
  return calls.filter((call) => call.startsWith("DELETE "));
}

beforeEach(() => {
  client = makeQueryClient();
  listPages = undefined;
  held = {};
  calls = [];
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
      limits: {
        fileBytes: 50_000_000,
        filePages: 200,
        filesPerUpload: 5,
        idleSeconds: 1,
        parallelUploads: 3,
        totalSeconds: 1,
        warningSeconds: 1,
      },
      version: "TEST-0.0.1",
    },
    [UPLOADS]: page([]),
    [QUERY]: page([paper(2), paper(1)]),
  };
  connectSession({ openPeriod });
  fakeUploads();
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const name = `${init.method ?? "GET"} ${path}`;
    calls.push(name);
    const later = held[name];
    if (later !== undefined) return later(init);
    const body: unknown =
      typeof init.body === "string" ? JSON.parse(init.body) : undefined;
    const first = (body as { offset?: number } | undefined)?.offset ?? 0;
    const listed = name === QUERY ? listPages?.[first] : undefined;
    // An address with a query that no answer names gets no answer: the test must name what is sent.
    const answer = listed ?? answers[name];
    if (answer === undefined) return Promise.reject(new TypeError("TEST"));
    return Promise.resolve(
      answer instanceof Response ? answer.clone() : Response.json(answer),
    );
  });
});

afterEach(() => {
  cleanup();
  dropPendingFiles();
  act(endPageLock);
});

/** Gives the way to the page before, for "Back" of the browser. */
async function show(language: Language = "en"): Promise<() => Promise<void>> {
  await client.query(meQuery);
  await client.query(publicConfigQuery);
  const router = createMemoryRouter(
    [
      { path: "/before", element: "TEST before" },
      { path: "/documents", element: <DocumentsPage /> },
    ],
    { initialEntries: ["/before", "/documents"] },
  );
  await renderWithText(
    <QueryClientProvider client={client}>
      <LiveRegions>
        <Toasts>
          <RouterProvider router={router} useTransitions={false} />
        </Toasts>
      </LiveRegions>
    </QueryClientProvider>,
    language,
  );
  await screen.findByRole("table");
  return () => router.navigate(-1);
}

function rows(): (string | null)[] {
  const table = document.querySelector("table");
  if (table === null) return [];
  return within(table)
    .getAllByRole("row", { hidden: true })
    .slice(1)
    .map((row) => row.textContent);
}

function press(name: string | RegExp): void {
  fireEvent.click(screen.getByRole("button", { name }));
}

/** The button that deletes takes a press only when the question stands there for a moment. */
async function buttonThatDeletes(name: string): Promise<HTMLElement> {
  const button = await screen.findByRole("button", { name });
  await waitFor(
    () => {
      expect(button.getAttribute("aria-disabled")).toBeNull();
    },
    { timeout: 3_000 },
  );
  return button;
}

async function pressDelete(name: string): Promise<void> {
  fireEvent.click(await buttonThatDeletes(name));
}

/**
 * Presses the button that deletes. The time for the second press of a double click ends only when the test
 * calls the returned function, so a slow computer changes nothing.
 */
async function pressDeleteAndHold(name: string): Promise<() => Promise<void>> {
  const button = await buttonThatDeletes(name);
  const start = globalThis.setTimeout;
  const held: (() => void)[] = [];
  vi.stubGlobal("setTimeout", (run: () => void, milliseconds?: number) => {
    if (milliseconds !== SECOND_PRESS_MILLISECONDS) {
      return start(run, milliseconds);
    }
    held.push(run);
    return undefined;
  });
  fireEvent.click(button);
  return async () => {
    expect(held.length).toBeGreaterThan(0);
    await act(async () => {
      for (const run of held) run();
      await new Promise((resolve) => start(resolve, 0));
    });
  };
}

/** The first press of a double tap opened the question, and this is the second one. */
function pressTooEarly(name: string, reason: string): void {
  const button = screen.getByRole("button", { name });
  expect(button.getAttribute("aria-disabled")).toBe("true");
  const id = button.getAttribute("aria-describedby") ?? "";
  expect(document.getElementById(id)?.textContent).toContain(reason);
  fireEvent.click(button);
}

function entries(row: string, words = "Actions for"): (string | null)[] {
  press(`${words} ${row}`);
  return screen.getAllByRole("menuitem").map((entry) => entry.textContent);
}

/** Opens the menu of a row and chooses "Delete". Gives the dialog. */
async function askFor(row: string, title: string): Promise<HTMLElement> {
  entries(row);
  fireEvent.click(screen.getByRole("menuitem", { name: "Delete" }));
  return screen.findByRole("dialog", { name: title });
}

function linesOf(dialog: HTMLElement): (string | null)[] {
  return [...dialog.querySelectorAll("p")].map((line) => line.textContent);
}

function buttonsOf(dialog: HTMLElement): (string | null)[] {
  return within(dialog)
    .getAllByRole("button")
    .map((button) => button.textContent);
}

/** The page has the button two times: one for a desktop and one for a phone. */
function openPanel(): Promise<HTMLElement> {
  const [button] = screen.getAllByRole("button", { name: "Upload documents" });
  if (button === undefined) throw new Error("There is no upload button");
  fireEvent.click(button);
  return screen.findByRole("complementary");
}

/** After a deletion the dialog stays until the second press of a double click is over. */
async function expectGone(): Promise<void> {
  await waitFor(
    () => {
      expect(screen.queryByRole("dialog")).toBeNull();
    },
    { timeout: 3_000 },
  );
}

/** The line comes with the answer about the uploads, after the list. */
async function openWork(): Promise<HTMLElement> {
  const line = await screen.findByText(/^In work \(/);
  const details = line.closest("details");
  if (details === null) throw new Error("The line does not open");
  details.open = true;
  return screen.getByRole("list", { name: "Files in work" });
}

it.each([
  [
    "en",
    "Actions for",
    "Delete",
    "Delete TEST-2?",
    [LAST],
    ["Delete document", "Cancel"],
  ],
  [
    "de",
    "Aktionen für",
    "Löschen",
    "TEST-2 löschen?",
    [
      "Die Datei, ihr Text und ihre Werte werden gelöscht. Backups behalten gesperrte Kopien höchstens 35 Tage, oder länger, wenn der Backup-Auftrag stoppt.",
    ],
    ["Dokument löschen", "Abbrechen"],
  ],
] as const)(
  "FR-10 the dialog names the document and says what goes for ever, and it sends nothing by itself: %s",
  async (language, actions, entry, title, lines, buttons) => {
    await show(language);
    expect(entries("TEST-2", actions).at(-1)).toBe(entry);
    fireEvent.click(screen.getByRole("menuitem", { name: entry }));
    const dialog = await screen.findByRole("dialog", { name: title });
    expect(linesOf(dialog)).toEqual(lines);
    expect(buttonsOf(dialog)).toEqual(buttons);
    // Never on a button, and never on the one that deletes.
    await waitFor(() => {
      expect(document.activeElement?.textContent).toBe(title);
    });
    press(buttons[1]);
    await expectGone();
    expect(sentRemovals()).toEqual([]);
    expect(rows()).toHaveLength(2);
  },
);

it("Escape deletes nothing", async () => {
  await show();
  await askFor("TEST-2", "Delete TEST-2?");
  const focused = document.activeElement ?? document.body;
  fireEvent.keyDown(focused, { key: "Escape" });
  fireEvent.keyUp(focused, { key: "Escape" });
  await expectGone();
  expect(sentRemovals()).toEqual([]);
  expect(rows()).toHaveLength(2);
});

it("FR-10 one press sends what the dialog said, once: the row goes, the lists are read again, a line says it, and the focus has a place", async () => {
  const path = removal(2, "version=1&last=true");
  answers[path] = DONE;
  await show();
  await askFor("TEST-2", "Delete TEST-2?");
  const before = calls.length;
  answers[QUERY] = page([paper(1)]);
  await pressDelete("Delete document");
  // A second press before the answer.
  press("Delete document");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
  await waitFor(() => {
    expect(rows()).toHaveLength(1);
  });
  expect(rows()[0]).toContain("TEST-1");
  expect(screen.getAllByText("TEST-2 is deleted.").length).toBeGreaterThan(0);
  await waitFor(() => {
    expect(calls.slice(before)).toEqual(
      expect.arrayContaining([path, QUERY, UPLOADS]),
    );
  });
  // The row and its menu are gone. The heading above the list says how many are left.
  await waitFor(() => {
    expect(document.activeElement?.textContent).toBe("1 document");
  });
});

it("the last document of the vault goes, and the focus is on the heading of the page", async () => {
  answers[QUERY] = page([paper(1)]);
  answers[removal(1, "version=1&last=true")] = DONE;
  await show();
  await askFor("TEST-1", "Delete TEST-1?");
  answers[QUERY] = page([]);
  await pressDelete("Delete document");
  await expectGone();
  expect(await screen.findByText("No documents yet.")).toBeTruthy();
  await waitFor(() => {
    expect(document.activeElement?.textContent).toBe("Documents");
  });
});

it("a document of a scan with others says that the scan stays, and sends that", async () => {
  const path = removal(2, "version=3&last=false");
  answers[QUERY] = page([paper(2, { sharesUpload: true, version: 3 })]);
  answers[path] = DONE;
  await show();
  const dialog = await askFor("TEST-2", "Delete TEST-2?");
  expect(linesOf(dialog)).toEqual([SHARED, STAYS]);
  await pressDelete("Delete document");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
});

it("not_found after a deletion is no fault: Already deleted", async () => {
  const path = removal(2, "version=1&last=true");
  answers[path] = refusal("not_found", 404);
  await show();
  await askFor("TEST-2", "Delete TEST-2?");
  answers[QUERY] = page([paper(1)]);
  await pressDelete("Delete document");
  await expectGone();
  expect(screen.getAllByText("Already deleted.").length).toBeGreaterThan(0);
  expect(document.body.textContent).not.toContain("does not exist");
  await waitFor(() => {
    expect(rows()).toHaveLength(1);
  });
  expect(sentRemovals()).toEqual([path]);
});

it("FR-10 after version_conflict the dialog reads again, says what goes now, and sends it only after a new press", async () => {
  const first = removal(2, "version=1&last=false");
  const second = removal(2, "version=1&last=true");
  answers[QUERY] = page([paper(2, { sharesUpload: true }), paper(1)]);
  answers[first] = refusal("version_conflict", 409);
  answers[second] = DONE;
  await show();
  const dialog = await askFor("TEST-2", "Delete TEST-2?");
  expect(linesOf(dialog)).toEqual([SHARED, STAYS]);
  // On another device somebody deleted the other document of the scan. Now the scan would go too.
  answers[QUERY] = page([paper(2, { name: "TEST-now" }), paper(1)]);
  await pressDelete("Delete document");
  const again = await screen.findByRole("dialog", { name: "Delete TEST-now?" });
  expect(again.textContent).toContain(CHANGED);
  expect(linesOf(again)).toEqual(expect.arrayContaining([LAST, GOES]));
  expect(again.textContent).not.toContain(STAYS);
  // The second press of a double click comes when the new question is there.
  press("Delete document");
  // Nothing more went to the service: the person has not seen this form yet.
  expect(sentRemovals()).toEqual([first]);
  await waitFor(() => {
    expect(document.activeElement?.textContent).toBe("Delete TEST-now?");
  });
  answers[QUERY] = page([paper(1)]);
  await pressDelete("Delete document");
  await expectGone();
  expect(sentRemovals()).toEqual([first, second]);
});

it("after version_conflict a document that no page of the list has is not called deleted, and nothing can be sent", async () => {
  const path = removal(2, "version=1&last=true");
  answers[path] = refusal("version_conflict", 409);
  await show();
  await askFor("TEST-2", "Delete TEST-2?");
  answers[QUERY] = page([paper(1)]);
  await pressDelete("Delete document");
  const dialog = await screen.findByRole("dialog");
  await waitFor(() => {
    expect(dialog.textContent).toContain(
      "This does not exist, or it was deleted.",
    );
  });
  expect(dialog.textContent).toContain(
    "The app could not read what would be deleted, so it deletes nothing.",
  );
  expect(buttonsOf(dialog)).toEqual(["Cancel"]);
  expect(document.body.textContent).not.toContain("Already deleted.");
  expect(sentRemovals()).toEqual([path]);
});

it("another fault stays in the dialog, and a new press sends the same again", async () => {
  const path = removal(2, "version=1&last=true");
  answers[path] = refusal("internal_error", 500);
  await show();
  const dialog = await askFor("TEST-2", "Delete TEST-2?");
  await pressDelete("Delete document");
  await waitFor(() => {
    expect(dialog.textContent).toContain(
      "You can try again. If it is deleted already, the app says so.",
    );
  });
  expect(linesOf(dialog)).toContain(LAST);
  answers[path] = DONE;
  answers[QUERY] = page([paper(1)]);
  await pressDelete("Delete document");
  await expectGone();
  expect(sentRemovals()).toEqual([path, path]);
});

it("a press that comes with the question deletes nothing, and the next one does", async () => {
  const path = removal(2, "version=1&last=true");
  answers[path] = DONE;
  await show();
  await askFor("TEST-2", "Delete TEST-2?");
  pressTooEarly("Delete document", LAST);
  answers[QUERY] = page([paper(1)]);
  await pressDelete("Delete document");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
});

it.each(["the connection breaks", "no answer comes in 10 seconds"])(
  "a deletion whose answer is lost is never called done: %s",
  async (way) => {
    const path = removal(2, "version=1&last=true");
    held[path] = (init) =>
      new Promise((_, reject) => {
        if (way === "the connection breaks") reject(new TypeError("TEST"));
        init.signal?.addEventListener("abort", () => {
          reject(new DOMException("TEST", "AbortError"));
        });
      });
    await show();
    const dialog = await askFor("TEST-2", "Delete TEST-2?");
    // The limit of the call is short here. Fake timers would stop requestAnimationFrame of jsdom for the next tests.
    const start = globalThis.setTimeout;
    vi.stubGlobal("setTimeout", (run: () => void, milliseconds?: number) =>
      start(run, milliseconds === 10_000 ? 20 : milliseconds),
    );
    await pressDelete("Delete document");
    await waitFor(() => {
      expect(dialog.textContent).toContain(
        "You can try again. If it is deleted already, the app says so.",
      );
    });
    expect(document.body.textContent).not.toContain("TEST-2 is deleted.");
    expect(document.body.textContent).not.toContain("Already deleted.");
    expect(rows()).toHaveLength(2);
    expect(sentRemovals()).toEqual([path]);
  },
);

it("while the deletion is on its way, Cancel and Escape do not close the dialog, and its fault is still told", async () => {
  const wait =
    "The deletion was sent, and the answer is not here yet. Please wait.";
  const path = removal(2, "version=1&last=true");
  const answer = Promise.withResolvers<Response>();
  held[path] = () => answer.promise;
  await show();
  const dialog = await askFor("TEST-2", "Delete TEST-2?");
  await pressDelete("Delete document");
  expect(dialog.textContent).not.toContain(wait);
  press("Cancel");
  await waitFor(() => {
    expect(linesOf(dialog)).toContain(wait);
  });
  const focused = document.activeElement ?? document.body;
  fireEvent.keyDown(focused, { key: "Escape" });
  fireEvent.keyUp(focused, { key: "Escape" });
  expect(screen.getByRole("dialog")).toBe(dialog);
  answer.resolve(refusal("internal_error", 500));
  await waitFor(() => {
    expect(dialog.textContent).toContain(
      "You can try again. If it is deleted already, the app says so.",
    );
  });
  await waitFor(() => {
    expect(linesOf(dialog)).not.toContain(wait);
  });
  // Nothing is on its way any more.
  press("Cancel");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
});

it("Cancel closes the dialog while it reads again after version_conflict, and nobody hears about a question that is gone", async () => {
  const path = removal(2, "version=1&last=true");
  answers[path] = refusal("version_conflict", 409);
  await show();
  await askFor("TEST-2", "Delete TEST-2?");
  const answer = Promise.withResolvers<Response>();
  held[QUERY] = () => answer.promise;
  const before = calls.length;
  await pressDelete("Delete document");
  await waitFor(() => {
    expect(calls.slice(before)).toEqual([path, QUERY]);
  });
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  press("Cancel");
  await expectGone();
  await act(async () => {
    answer.resolve(Response.json(page([paper(2, { name: "TEST-now" })])));
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await waitFor(() => {
    expect(rows()[0]).toContain("TEST-now");
  });
  expect(document.body.textContent).not.toContain("decide again");
  expect(sentRemovals()).toEqual([path]);
});

it("a file with a virus can only be deleted, and the menu offers it", async () => {
  const path = removal(1, "version=1&last=true");
  answers[QUERY] = page([paper(1, { readingState: "BLOCKED" })]);
  answers[path] = DONE;
  await show();
  expect(rows()[0]).toContain("Virus found. The file can only be deleted");
  expect(entries("TEST-1")).toEqual(["Rename", "Delete"]);
  fireEvent.click(screen.getByRole("menuitem", { name: "Delete" }));
  await screen.findByRole("dialog", { name: "Delete TEST-1?" });
  answers[QUERY] = page([]);
  await pressDelete("Delete document");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
});

it.each([
  [
    "a damaged document",
    { contentDamaged: true },
    "This document cannot be read. The other documents are not affected. Contact the operator.",
    ["This cannot be read, so nobody knows its name.", LAST],
  ],
  [
    "a document without its old key",
    { oldKeyMissing: true },
    "This document cannot be read now. Nothing was deleted. Contact the operator.",
    [
      "This cannot be read now. The operator can perhaps still save it. If you delete it, nobody can save it any more.",
      LAST,
    ],
  ],
] as const)(
  "%s has only Delete in its menu, and the dialog names no document",
  async (_, mark, words, lines) => {
    const path = removal(3, "version=1&last=true");
    answers[QUERY] = page([unopened(3, mark), paper(1)]);
    answers[path] = DONE;
    await show();
    expect(entries(words)).toEqual(["Delete"]);
    fireEvent.click(screen.getByRole("menuitem", { name: "Delete" }));
    const dialog = await screen.findByRole("dialog", {
      name: "Delete this document?",
    });
    expect(dialog.textContent).toContain(lines[0]);
    expect(linesOf(dialog)).toContain(lines[1]);
    answers[QUERY] = page([paper(1)]);
    await pressDelete("Delete document");
    await expectGone();
    expect(sentRemovals()).toEqual([path]);
    expect(
      screen.getAllByText("The document is deleted.").length,
    ).toBeGreaterThan(0);
  },
);

it("a document without the word of the service about its scan has no Delete: the page guesses nothing", async () => {
  answers[QUERY] = page([
    unopened(3, { contentDamaged: true }, { sharesUpload: undefined }),
    paper(1, { sharesUpload: undefined }),
  ]);
  await show();
  // The damaged one has no menu at all, the other one only what does not delete.
  expect(within(screen.getByRole("table")).getAllByRole("button")).toHaveLength(
    1,
  );
  expect(entries("TEST-1")).toEqual(["Rename", "Download original"]);
});

it("the line In work deletes a file that waits, failed, has a virus or does not open, with the number of its documents", async () => {
  const twice = idOf(2003);
  const path = `DELETE /api/uploads/${twice}?version=4&documents=2`;
  answers[UPLOADS] = page([
    upload(1, { readingState: "READING" }),
    upload(2),
    upload(3, {
      readingState: "FAILED",
      problem: "file_damaged",
      version: 4,
      documentIds: [idOf(1), idOf(2)],
    }),
    upload(4, { readingState: "BLOCKED" }),
    upload(5, { readingState: "SPLIT_REVIEW" }),
    upload(6, {
      name: undefined,
      readingState: undefined,
      contentDamaged: true,
    }),
  ]);
  answers[QUERY] = page([
    paper(2, { uploadId: twice, sharesUpload: true }),
    paper(1, { uploadId: twice, sharesUpload: true }),
    paper(9),
  ]);
  answers[path] = DONE;
  await show();
  const work = await openWork();
  const offered = within(work)
    .getAllByRole("button")
    .map((button) => button.getAttribute("aria-label") ?? button.textContent);
  // Not the one that is read now, and not the one that waits for a decision.
  expect(offered).toEqual([
    "Delete TEST-file-2.pdf",
    "Delete TEST-file-3.pdf",
    "Delete TEST-file-4.pdf",
    "Delete",
  ]);
  fireEvent.click(
    within(work).getByRole("button", { name: "Delete TEST-file-3.pdf" }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Delete TEST-file-3.pdf?",
  });
  // Two papers of one scan: both go, and the dialog says so before the press.
  expect(linesOf(dialog)).toEqual([
    `The file and its 2 documents are deleted, with their texts and their values. ${BACKUPS}`,
  ]);
  expect(buttonsOf(dialog)).toEqual(["Delete file and 2 documents", "Cancel"]);
  answers[QUERY] = page([paper(9)]);
  answers[UPLOADS] = page([]);
  await pressDelete("Delete file and 2 documents");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
  // Both documents of the scan leave the list at once.
  await waitFor(() => {
    expect(rows()).toHaveLength(1);
  });
  expect(rows()[0]).toContain("TEST-9");
});

it("a file that never became a document says so", async () => {
  const path = `DELETE /api/uploads/${idOf(2004)}?version=1&documents=0`;
  answers[UPLOADS] = page([upload(4, { readingState: "BLOCKED" })]);
  answers[path] = DONE;
  await show();
  fireEvent.click(
    within(await openWork()).getByRole("button", {
      name: "Delete TEST-file-4.pdf",
    }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Delete TEST-file-4.pdf?",
  });
  expect(linesOf(dialog)).toEqual([
    `The file is deleted. It never became a document. ${BACKUPS}`,
  ]);
  answers[UPLOADS] = page([]);
  await pressDelete("Delete file");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
  expect(
    screen.getAllByText("TEST-file-4.pdf is deleted.").length,
  ).toBeGreaterThan(0);
});

it("after version_conflict an upload is read again: its documents are counted new, and only a new press sends", async () => {
  const id = idOf(2002);
  const first = `DELETE /api/uploads/${id}?version=1&documents=0`;
  const second = `DELETE /api/uploads/${id}?version=2&documents=1`;
  answers[UPLOADS] = page([upload(2)]);
  answers[first] = refusal("version_conflict", 409);
  answers[second] = DONE;
  await show();
  fireEvent.click(
    within(await openWork()).getByRole("button", {
      name: "Delete TEST-file-2.pdf",
    }),
  );
  await screen.findByRole("dialog", { name: "Delete TEST-file-2.pdf?" });
  // The app has read the file in the meantime. It is no upload in work any more, and it has a document.
  answers[UPLOADS] = page([]);
  answers[`GET /api/uploads/${id}`] = upload(2, {
    version: 2,
    readingState: "READ",
    documentIds: [idOf(7)],
  });
  await pressDelete("Delete file");
  const again = await screen.findByRole("button", {
    name: "Delete file and document",
  });
  const dialog = screen.getByRole("dialog");
  expect(dialog.textContent).toContain(CHANGED);
  expect(linesOf(dialog)).toContain(
    `The file and its document are deleted, with its text and its values. ${BACKUPS}`,
  );
  expect(sentRemovals()).toEqual([first]);
  expect(again.textContent).toBe("Delete file and document");
  await pressDelete("Delete file and document");
  await expectGone();
  expect(sentRemovals()).toEqual([first, second]);
});

/** One file that the service has stored, as the upload panel knows it: only its name and the ID. */
async function storeFile(id: string): Promise<void> {
  answers["POST /api/uploads"] = { id, version: 1 };
  const file = new File(["%PDF-"], "TEST-sent.pdf");
  act(() => {
    sendFiles([{ file, mediaType: "application/pdf" }], "TEST-mark");
  });
  await waitFor(() => {
    expect(contentCalls()).toHaveLength(1);
  });
  await act(async () => {
    contentCalls()[0]?.answer(200, {});
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

it("the upload panel deletes a stored file: the dialog reads from the service what goes, and then asks", async () => {
  const id = idOf(2001);
  const path = `DELETE /api/uploads/${id}?version=5&documents=1`;
  answers[path] = DONE;
  await show();
  await storeFile(id);
  const panel = await openPanel();
  // The file is read already, so the list of the uploads in work does not have it.
  answers[`GET /api/uploads/${id}`] = upload(1, {
    id,
    version: 5,
    name: "TEST-sent.pdf",
    readingState: "READ",
    documentIds: [idOf(2)],
  });
  fireEvent.click(
    within(panel).getByRole("button", { name: "Delete TEST-sent.pdf" }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Delete TEST-sent.pdf?",
  });
  await within(dialog).findByRole("button", {
    name: "Delete file and document",
  });
  expect(linesOf(dialog)).toEqual([
    `The file and its document are deleted, with its text and its values. ${BACKUPS}`,
  ]);
  expect(sentRemovals()).toEqual([]);
  answers[QUERY] = page([paper(1)]);
  await pressDelete("Delete file and document");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
  // Its row is gone from the panel, and the focus is on the list of the files.
  await waitFor(() => {
    expect(panel.textContent).not.toContain("TEST-sent.pdf");
  });
  await waitFor(() => {
    expect(document.activeElement?.getAttribute("aria-label")).toBe(
      "Chosen files",
    );
  });
});

it("while the dialog of the upload panel reads, the button that deletes has its place already, and no press on it counts", async () => {
  const id = idOf(2001);
  const path = `DELETE /api/uploads/${id}?version=1&documents=0`;
  answers[path] = DONE;
  await show();
  await storeFile(id);
  const panel = await openPanel();
  const answer = Promise.withResolvers<Response>();
  held[`GET /api/uploads/${id}`] = () => answer.promise;
  fireEvent.click(
    within(panel).getByRole("button", { name: "Delete TEST-sent.pdf" }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Delete TEST-sent.pdf?",
  });
  expect(buttonsOf(dialog)).toEqual(["Delete file", "Cancel"]);
  const reading = "The app reads what would be deleted.";
  pressTooEarly("Delete file", reading);
  // Also a long read does not turn it on.
  await new Promise((resolve) => setTimeout(resolve, 1_000));
  pressTooEarly("Delete file", reading);
  answer.resolve(Response.json(upload(1, { id, name: "TEST-sent.pdf" })));
  const line = `The file is deleted. It never became a document. ${BACKUPS}`;
  await waitFor(() => {
    expect(linesOf(dialog)).toEqual([line]);
  });
  // The press was on its way to "Cancel" or to the opener when the answer came.
  pressTooEarly("Delete file", line);
  expect(sentRemovals()).toEqual([]);
  await pressDelete("Delete file");
  await expectGone();
  expect(sentRemovals()).toEqual([path]);
});

it("the upload panel says Already deleted for a stored file that the service does not have any more", async () => {
  const id = idOf(2001);
  await show();
  await storeFile(id);
  const panel = await openPanel();
  answers[`GET /api/uploads/${id}`] = refusal("not_found", 404);
  fireEvent.click(
    within(panel).getByRole("button", { name: "Delete TEST-sent.pdf" }),
  );
  await expectGone();
  expect(screen.getAllByText("Already deleted.").length).toBeGreaterThan(0);
  expect(panel.textContent).not.toContain("TEST-sent.pdf");
  expect(sentRemovals()).toEqual([]);
});

it("the upload panel sends nothing when it cannot read what would go", async () => {
  const id = idOf(2001);
  await show();
  await storeFile(id);
  const panel = await openPanel();
  answers[`GET /api/uploads/${id}`] = refusal("internal_error", 500);
  fireEvent.click(
    within(panel).getByRole("button", { name: "Delete TEST-sent.pdf" }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Delete TEST-sent.pdf?",
  });
  await waitFor(() => {
    expect(dialog.textContent).toContain(
      "The app could not read what would be deleted, so it deletes nothing.",
    );
  });
  expect(buttonsOf(dialog)).toEqual(["Cancel"]);
  expect(sentRemovals()).toEqual([]);
});

it("NFR-67 another login closes the dialog and takes the name away, and nothing is sent", async () => {
  answers[QUERY] = page([paper(1, { name: "CANARY-of-a" })]);
  await show();
  await askFor("CANARY-of-a", "Delete CANARY-of-a?");
  // Another person has unlocked in another tab, and this page stays (app/pageLockEvents.ts).
  answers[QUERY] = page([paper(2, { name: "TEST-of-b" })]);
  act(() => {
    clearPage(client, () => undefined);
  });
  await waitFor(() => {
    expect(rows()[0]).toContain("TEST-of-b");
  });
  expect(screen.queryByRole("dialog")).toBeNull();
  expect(document.body.textContent).not.toContain("CANARY");
  expect(sentRemovals()).toEqual([]);
  // The focus was in the dialog of the person before. Now it is on the new list.
  await waitFor(() => {
    expect(document.activeElement?.textContent).toBe("1 document");
  });
});

it("NFR-67 another login between the answer of the deletion and the end of the dialog: no line brings the name back", async () => {
  answers[QUERY] = page([paper(1, { name: "CANARY-of-a" })]);
  answers[removal(1, "version=1&last=true")] = DONE;
  await show();
  await askFor("CANARY-of-a", "Delete CANARY-of-a?");
  answers[QUERY] = page([]);
  const endWait = await pressDeleteAndHold("Delete document");
  // The document is deleted, and the dialog waits for a second press.
  await screen.findByText("No documents yet.");
  expect(screen.getByRole("dialog").textContent).toContain("CANARY-of-a");
  answers[QUERY] = page([paper(2, { name: "TEST-of-b" })]);
  act(() => {
    clearPage(client, () => undefined);
  });
  await waitFor(() => {
    expect(rows()[0]).toContain("TEST-of-b");
  });
  await endWait();
  expect(screen.queryByRole("dialog")).toBeNull();
  expect(document.body.textContent).not.toContain("CANARY");
});

it("Back of the browser between the answer of the deletion and the end of the dialog: a line still says that it is deleted", async () => {
  answers[removal(2, "version=1&last=true")] = DONE;
  const goBack = await show();
  await askFor("TEST-2", "Delete TEST-2?");
  answers[QUERY] = page([paper(1)]);
  const endWait = await pressDeleteAndHold("Delete document");
  await waitFor(() => {
    expect(rows()).toHaveLength(1);
  });
  expect(screen.getByRole("dialog").textContent).toContain("TEST-2");
  await act(goBack);
  expect(screen.getByText("TEST before")).toBeTruthy();
  expect(screen.queryByRole("dialog")).toBeNull();
  await endWait();
  expect(screen.getAllByText("TEST-2 is deleted.").length).toBeGreaterThan(0);
});

it("the row of the upload panel goes with the answer of the deletion, and the dialog is still there", async () => {
  const id = idOf(2001);
  answers[`DELETE /api/uploads/${id}?version=1&documents=0`] = DONE;
  await show();
  await storeFile(id);
  const panel = await openPanel();
  answers[`GET /api/uploads/${id}`] = upload(1, { id, name: "TEST-sent.pdf" });
  fireEvent.click(
    within(panel).getByRole("button", { name: "Delete TEST-sent.pdf" }),
  );
  const endWait = await pressDeleteAndHold("Delete file");
  await waitFor(() => {
    expect(panel.textContent).not.toContain("TEST-sent.pdf");
  });
  expect(screen.getByRole("dialog").textContent).toContain("TEST-sent.pdf");
  await endWait();
  await expectGone();
  await waitFor(() => {
    expect(document.activeElement?.getAttribute("aria-label")).toBe(
      "Chosen files",
    );
  });
});

it("after version_conflict the page reads at most 20 other pages of the list for one document", async () => {
  const path = removal(2, "version=1&last=true");
  answers[path] = refusal("version_conflict", 409);
  // 30 pages. The document is on none of them any more.
  answers[QUERY] = page([paper(2)], 1500);
  await show();
  await askFor("TEST-2", "Delete TEST-2?");
  answers[QUERY] = page([paper(1)], 1500);
  const before = calls.filter((call) => call === QUERY).length;
  await pressDelete("Delete document");
  const dialog = screen.getByRole("dialog");
  // Nobody read the other pages, so nobody says that the document is gone.
  await waitFor(() => {
    expect(dialog.textContent).toContain(
      "This was changed in another window or on another device.",
    );
  });
  expect(buttonsOf(dialog)).toEqual(["Cancel"]);
  expect(dialog.textContent).not.toContain("does not exist");
  expect(calls.filter((call) => call === QUERY).length - before).toBe(21);
});
