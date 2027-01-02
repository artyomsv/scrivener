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
import { storedTexts } from "../../test/browserStorage";
import { account, button, fake, LOST, settle } from "../../test/fakeAccount";
import {
  askAgain,
  downloads,
  EXPORT,
  exportState,
  load,
  loadExport,
  openExport,
  openParts,
  pageText,
  partButton,
  PATH,
  prepare,
  PREPARE,
  questions,
  refusal,
  rows,
  startedExports,
  startFakeExport,
  view,
  WARNING,
} from "../../test/fakeExport";
import { meQuery } from "../startQueries";

const OVER = "The list of parts is no longer valid.";
const WAIT = "Wait until the part that runs is ready.";
const LIST = "You have a list of parts of an export.";

beforeAll(loadExport);

beforeEach(startFakeExport);

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  act(endPageLock);
  dropFilesAtLogout();
  dropReturnPath();
});

function pathOf(part: number): string {
  return `/api/exports/${EXPORT}/parts/${String(part)}`;
}

/** No part can be pressed. */
function expectNoPart(): void {
  expect(rows()).toEqual([]);
  expect(screen.queryByRole("button", { name: /: part \d/ })).toBeNull();
}

describe("a part", () => {
  it("is started, and the page never says that it is done", async () => {
    await openParts();
    expect(rows()).toEqual([
      "export-1.zip400 kB. Not loaded yet",
      "export-2.zip200 kB. Not loaded yet",
    ]);
    const before = questions.count;
    await load(1);
    // No name in the attribute: an error can never get the name of a part.
    expect(downloads).toEqual([[pathOf(1), ""]]);
    expect(questions.count).toBe(before + 1);
    expect(rows()[0]).toMatch(/^export-1\.zip400 kB\. Started at \d\d:\d\d$/);
    expect(rows()[1]).toBe("export-2.zip200 kB. Not loaded yet");
    await askAgain();
    partButton("Download again", 1);
    expect(pageText()).not.toMatch(/\b(done|ready|saved it|complete)\b/i);
    expect(pageText()).toContain(
      "The app cannot see if your browser saved the file.",
    );
    expect(pageText()).toContain(
      "You need all 2 files, from export-1.zip to export-2.zip.",
    );
    await load(1, "Download again");
    expect(downloads).toHaveLength(2);
  });

  it("gets one question and one download after a double press", async () => {
    await openParts();
    const before = questions.count;
    const pressed = partButton("Download", 1);
    act(() => {
      pressed.click();
      pressed.click();
      partButton("Download", 2).click();
    });
    await settle();
    expect(questions.count).toBe(before + 1);
    expect(downloads).toEqual([[pathOf(1), ""]]);
  });

  it("waits while another one runs", async () => {
    await openParts();
    exportState({ partRunning: true });
    await load(1);
    expect(downloads).toEqual([]);
    expect(pageText()).toContain(WAIT);
    await load(2);
    expect(downloads).toEqual([]);

    exportState({ partRunning: false });
    await askAgain();
    expect(pageText()).not.toContain(WAIT);
    await load(1);
    partButton("Runs now", 1);
    expect(partButton("Download", 2).getAttribute("aria-disabled")).toBe(
      "true",
    );
  });

  it.each([
    ["too_many_requests", 429],
    ["service_unavailable", 503],
    ["internal_error", 500],
  ])("does not start after %s, and the page says it", async (code, status) => {
    await openParts();
    exportState(refusal(code, status));
    await load(2);
    await screen.findByText("Part 2 did not start.");
    expect(downloads).toEqual([]);
    expect(rows()[1]).toBe("export-2.zip200 kB. Not loaded yet");
  });

  it("does not start without a connection", async () => {
    await openParts();
    fake.answers[`GET /api/exports/${EXPORT}`] = LOST;
    await load(1);
    await screen.findByText("Part 1 did not start.");
    expect(downloads).toEqual([]);
  });

  it("without a file has only the lists", async () => {
    fake.answers["POST /api/exports"] = view(EXPORT, 0);
    await openExport();
    await prepare();
    await screen.findByRole("heading", { name: "1 part, only the lists" });
    expect(pageText()).toContain("You need the file export-1.zip.");
  });
});

describe("a list that is over", () => {
  it("offers no part any more when a press finds it out", async () => {
    await openParts();
    exportState(refusal("not_found", 404));
    await load(2);
    await screen.findByText(OVER);
    expectNoPart();
    expect(downloads).toEqual([]);
    expect(pageText()).toContain(WARNING);
    expect(button(PREPARE)).not.toBeNull();
    expect(document.activeElement?.textContent).toBe("Export");
  });

  it("offers no part any more when the page asks by itself", async () => {
    await openParts();
    exportState(refusal("not_found", 404));
    await askAgain();
    await screen.findByText(OVER);
    expectNoPart();
  });
});

describe("a lock between two parts", () => {
  it("takes the parts away, and after the unlock they are there again", async () => {
    const router = await openParts();
    await load(1);
    account("LOCKED");
    act(() => {
      lockPage(fake.client, "USER_LOCK", { state: "DONE" });
    });
    await screen.findByRole("heading", { name: "Unlock your vault" });
    expectNoPart();
    expect(pageText()).toContain(LIST);
    expect(pageText()).not.toContain(EXPORT);

    account("OPEN");
    act(endPageLock);
    await act(() => router.navigate(PATH));
    await screen.findByRole("heading", { name: /together$/ });
    expect(rows()[0]).toContain("Started at");
    await askAgain();
    await load(2);
    expect(downloads).toEqual([
      [pathOf(1), ""],
      [pathOf(2), ""],
    ]);
    // The same list, so the service asked for no new check.
    expect(startedExports()).toHaveLength(1);
  });

  it("starts nothing when the lock comes during the question", async () => {
    await openParts();
    const answer = Promise.withResolvers<object>();
    exportState(answer.promise);
    await load(1);
    account("LOCKED");
    act(() => {
      lockPage(fake.client, "USER_LOCK", { state: "DONE" });
    });
    answer.resolve({ partRunning: false });
    await settle();
    expect(downloads).toEqual([]);
  });
});

describe("the ID of the export", () => {
  it("is in no title, in no address of the app and in no store", async () => {
    const router = await openParts();
    await load(1);
    expect(document.title).toMatch(/^Export - /);
    const { pathname, search, hash, state } = router.state.location;
    const places = [document.title, pathname, search, hash];
    places.push(JSON.stringify(state), ...storedTexts(), pageText());
    expect(places.filter((place) => place.includes(EXPORT))).toEqual([]);
  });
});

describe("the list goes", () => {
  it("with another login in this browser", async () => {
    await openParts();
    account("OPEN", undefined, { loginMark: "TEST-mark-b" });
    await act(() =>
      fake.client.invalidateQueries({ queryKey: meQuery.queryKey }),
    );
    await screen.findByRole("button", { name: PREPARE });
    expectNoPart();
    // The first person comes back: the list is gone for good.
    account("OPEN");
    await act(() =>
      fake.client.invalidateQueries({ queryKey: meQuery.queryKey }),
    );
    await settle();
    expectNoPart();
  });

  it("with a logout", async () => {
    await openParts();
    act(dropFilesAtLogout);
    await screen.findByRole("button", { name: PREPARE });
    expectNoPart();
  });

  it("not with another page of the app", async () => {
    const router = await openParts();
    await act(() => router.navigate("/settings"));
    expectNoPart();
    await act(() => router.navigate(-1));
    await screen.findByRole("heading", { name: /together$/ });
    expect(rows()).toHaveLength(2);
    fireEvent.click(button("Make a new list"));
    await screen.findByRole("button", { name: PREPARE });
    expectNoPart();
  });
});
