import { act, cleanup, fireEvent, screen } from "@testing-library/react";
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from "vitest";
import { dropFilesAtLogout } from "../../session/filesAtLogout";
import { endPageLock } from "../../session/lockedPage";
import { lockPage } from "../../session/lockPage";
import { dropReturnPath } from "../../session/returnPath";
import { account, button, fake, flags, settle } from "../../test/fakeAccount";
import {
  checks,
  documents,
  downloads,
  loadExport,
  NEWER,
  openExport,
  openParts,
  pageText,
  PREPARE,
  prepare,
  refusal,
  startedExports,
  startFakeExport,
  view,
  WARNING,
} from "../../test/fakeExport";
import { CHECK, confirmWith, VAULT_CODE } from "../../test/fakeSetup";

// P26 before the list of parts is there. exportParts.test.tsx shows what comes after it.

const START = "POST /api/exports";

beforeAll(loadExport);

beforeEach(startFakeExport);

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  act(endPageLock);
  dropFilesAtLogout();
  dropReturnPath();
});

/** True if the first text stands before the second one in the page. */
function isBefore(first: HTMLElement, second: HTMLElement): boolean {
  const place = first.compareDocumentPosition(second);
  return (place & Node.DOCUMENT_POSITION_FOLLOWING) !== 0;
}

describe("before the button", () => {
  it.each([
    [
      "en",
      WARNING,
      PREPARE,
      "What is not in it yet",
      "Your returns and your questions",
      "Delete your account only after that.",
    ],
    [
      "de",
      "Die Dateien sind nicht verschlüsselt.",
      "Export vorbereiten",
      "Was noch nicht darin ist",
      "Ihre Erklärungen und Ihre Fragen",
      "Löschen Sie Ihr Konto erst danach.",
    ],
  ] as const)(
    "stands the warning, and what is not inside: %s",
    async (language, warning, name, missing, ...sentences) => {
      await openExport(language);
      const pressed = await screen.findByRole("button", { name });
      expect(isBefore(screen.getByText(warning), pressed)).toBe(true);
      const title = screen.getByRole("heading", { level: 3, name: missing });
      expect(isBefore(title, pressed)).toBe(true);
      for (const sentence of sentences) expect(pageText()).toContain(sentence);
    },
  );

  it("stands the number of the documents, and no size that nobody knows", async () => {
    await openExport();
    await screen.findByRole("button", { name: PREPARE });
    expect(pageText()).toContain("3 documents");
    expect(pageText()).not.toMatch(/\d [kM]B/);
  });
});

describe("an empty vault", () => {
  beforeEach(() => {
    documents(0);
    fake.answers["GET /api/uploads?offset=0&limit=1"] = { items: [], total: 0 };
    fake.answers["GET /api/periods"] = { items: [] };
  });

  it("has nothing to export and asks for no check", async () => {
    await openExport();
    await screen.findByText("There is nothing to export.");
    expect(screen.queryByRole("button", { name: PREPARE })).toBeNull();
  });

  it.each([
    ["an upload", "GET /api/uploads?offset=0&limit=1", { items: [], total: 1 }],
    ["a year", "GET /api/periods", { items: [{}] }],
  ])("is not empty with %s", async (_what, name, answer) => {
    fake.answers[name] = answer;
    await openExport();
    await screen.findByRole("button", { name: PREPARE });
    expect(pageText()).toContain("0 documents");
  });
});

describe("each list needs a new check", () => {
  it("sends the passed check with the request, and only once", async () => {
    await openParts();
    expect(startedExports()).toEqual([CHECK]);
    expect(checks()).toBe(1);
    expect(pageText()).toContain(WARNING);
    expect(pageText()).toContain("This export does not have everything.");
  });

  it("asks for the key again before a second list", async () => {
    await openParts();
    fireEvent.click(button("Make a new list"));
    await screen.findByRole("button", { name: PREPARE });
    expect(pageText()).toContain(WARNING);
    fake.answers[START] = view(NEWER, 1_000);
    fireEvent.click(button(PREPARE));
    await settle();
    expect(startedExports()).toHaveLength(1);
    await confirmWith(VAULT_CODE);
    await screen.findByRole("heading", { name: "1 part, 1 kB" });
    expect(checks()).toBe(2);
    expect(startedExports()).toHaveLength(2);
  });

  it("starts nothing when the person does not confirm", async () => {
    await openExport();
    fireEvent.click(await screen.findByRole("button", { name: PREPARE }));
    await screen.findByText("You want to export all your documents.");
    fireEvent.click(button("Cancel"));
    await settle();
    expect(startedExports()).toEqual([]);
    expect(button(PREPARE).getAttribute("aria-disabled")).toBeNull();
  });

  it("sends one request after a double press", async () => {
    await openExport();
    const pressed = await screen.findByRole("button", { name: PREPARE });
    // In one step: the page has not drawn the first press yet.
    act(() => {
      pressed.click();
      pressed.click();
    });
    await confirmWith(VAULT_CODE);
    await screen.findByRole("heading", { name: /together$/ });
    expect(checks()).toBe(1);
    expect(startedExports()).toHaveLength(1);
  });
});

describe("while the list is made", () => {
  it("says so, and a lock throws the answer away", async () => {
    const answer = Promise.withResolvers<object>();
    fake.answers[START] = answer.promise;
    const router = await openExport();
    await prepare();
    await screen.findByText("Making the list of parts...");
    account("LOCKED");
    act(() => {
      lockPage(fake.client, "USER_LOCK", { state: "DONE" });
    });
    await screen.findByRole("heading", { name: "Unlock your vault" });
    answer.resolve(view());
    await settle();
    expect(pageText()).not.toContain("a list of parts of an export");

    account("OPEN");
    act(endPageLock);
    await act(() => router.navigate("/settings/export"));
    await screen.findByRole("button", { name: PREPARE });
    expect(pageText()).toContain(WARNING);
  });
});

describe("when the list cannot be made", () => {
  it("shows the error, and the way back has the warning and a new check", async () => {
    fake.answers[START] = refusal("internal_error", 500);
    await openExport();
    await prepare();
    await screen.findByText("The export cannot be prepared.");
    expect(screen.queryByRole("button", { name: PREPARE })).toBeNull();
    fireEvent.click(button("Try again"));
    await screen.findByRole("button", { name: PREPARE });
    expect(pageText()).toContain(WARNING);
    expect(startedExports()).toHaveLength(1);
  });

  it("says that a part of the last export still runs", async () => {
    fake.answers[START] = refusal("state_conflict", 409);
    await openExport();
    await prepare();
    await screen.findByText("A part of your last export is still on its way.");
    expect(button(PREPARE)).not.toBeNull();
  });

  it("says nothing about a part when the check itself is refused", async () => {
    fake.answers["POST /api/vault/checks"] = refusal("state_conflict", 409);
    await openExport();
    await prepare();
    await screen.findByText("The export cannot be prepared.");
    expect(pageText()).not.toContain("still on its way");
  });

  it("is gone when the flag is off by now", async () => {
    fake.answers[START] = () => {
      flags();
      return refusal("not_found", 404);
    };
    await openExport();
    await prepare();
    await screen.findByText("This page does not exist.");
  });
});

describe("with the flag off", () => {
  it("there is no page, and the settings do not name it", async () => {
    flags();
    const router = await openExport();
    await screen.findByText("This page does not exist.");
    await act(() => router.navigate("/settings"));
    await screen.findByRole("link", { name: "Keys" });
    expect(screen.queryByRole("link", { name: "Export" })).toBeNull();
    expect(downloads).toEqual([]);
  });

  it("the settings name it with the flag", async () => {
    await openExport();
    await screen.findByRole("button", { name: PREPARE });
    const link = screen.getByRole("link", { name: "Export" });
    expect(link.getAttribute("aria-current")).toBe("page");
  });
});
