import { act, cleanup, screen } from "@testing-library/react";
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
import { keepExport } from "../../session/preparedExport";
import { dropReturnPath } from "../../session/returnPath";
import { account, fake } from "../../test/fakeAccount";
import {
  askAgain,
  downloads,
  ENDS_AT,
  EXPORT,
  exportState,
  load,
  loadExport,
  openExport,
  openParts,
  pageText,
  partButton,
  rows,
  startFakeExport,
} from "../../test/fakeExport";

// What the page of P26 cannot know, and what the person has to check. exportParts.test.tsx has the rest.

const LIST = "You have a list of parts of an export.";

beforeAll(loadExport);

beforeEach(startFakeExport);

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.useRealTimers();
  act(endPageLock);
  dropFilesAtLogout();
  dropReturnPath();
});

describe("a part that the service does not name", () => {
  it("is not the one of this page after that one has ended", async () => {
    await openParts();
    await load(1);
    partButton("Runs now", 1);
    await askAgain();
    // The browser starts an older download again, past this page.
    exportState({ partRunning: true });
    await askAgain();
    expect(screen.queryByRole("button", { name: /^Runs now/ })).toBeNull();
    for (const pressed of [
      partButton("Download again", 1),
      partButton("Download", 2),
    ]) {
      expect(pressed.getAttribute("aria-disabled")).toBe("true");
    }
    expect(pageText()).toContain("Wait until the part that runs is ready.");
  });

  it("can let the next one fail, and the page promises nothing", async () => {
    await openParts();
    await load(1);
    // The request of the browser is still on its way, so the service says that no part runs.
    await askAgain();
    await load(2);
    expect(downloads).toHaveLength(2);
    expect(rows()[1]).toMatch(/Started at \d\d:\d\d$/);
    expect(pageText()).toContain("If your browser shows a failed download");
    expect(pageText()).not.toMatch(/\b(done|saved it|complete)\b/i);
  });
});

describe("a file that is missing in the export", () => {
  it.each([
    [
      "en",
      "1 part, only the lists",
      'Open README.txt in export-1.zip. The numbers "Uploads without an original" and "Entries that do not open" must be 0.',
      "Look in each ZIP file for a file missing.csv, also when both numbers are 0.",
      "If a file or an entry is missing, do what section 3 of README.txt says.",
      "Delete your account only when you have checked this",
    ],
    [
      "de",
      "1 Teil, nur die Listen",
      "Öffnen Sie README.txt in export-1.zip. Die Zahlen «Uploads ohne Original» und «Einträge, die sich nicht öffnen» müssen 0 sein.",
      "Suchen Sie in jeder ZIP-Datei eine Datei missing.csv, auch wenn beide Zahlen 0 sind.",
      "Fehlt eine Datei oder ein Eintrag, dann tun Sie, was im Abschnitt 3 von README.txt steht.",
      "Löschen Sie Ihr Konto erst, wenn Sie das geprüft",
    ],
  ] as const)(
    "is found with what the page says, also when nobody opens a section: %s",
    async (language, title, ...sentences) => {
      // Each upload of this vault can be blocked or damaged. No missing.csv names them.
      keepExport(
        { id: EXPORT, parts: [{ number: 1, approxBytes: 0 }], endsAt: ENDS_AT },
        undefined,
      );
      await openExport(language);
      await screen.findByRole("heading", { name: title });
      const shown = [...document.querySelectorAll("p")]
        .filter((each) => each.closest("details") === null)
        .map((each) => each.textContent)
        .join(" ");
      for (const sentence of sentences) expect(shown).toContain(sentence);
    },
  );
});

describe("the page for the unlock", () => {
  it("says nothing about a list after its end", async () => {
    await openParts();
    account("LOCKED");
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval"] });
    act(() => {
      lockPage(fake.client, "USER_LOCK", { state: "DONE" });
    });
    await screen.findByRole("heading", { name: "Unlock your vault" });
    expect(pageText()).toContain(LIST);
    expect(pageText()).toContain("if the list is still valid");
    vi.spyOn(Date, "now").mockReturnValue(Date.parse(ENDS_AT) + 60_000);
    act(() => {
      vi.advanceTimersByTime(30_000);
    });
    expect(pageText()).toContain("Unlock your vault");
    expect(pageText()).not.toContain(LIST);
  });
});
