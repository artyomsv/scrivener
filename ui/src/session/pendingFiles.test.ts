import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { clearStorages, store, storedTexts } from "../test/browserStorage";
import { contentCalls, runningCalls, fakeUploads } from "../test/fakeUploads";
import { watchConsole } from "../test/watchConsole";
import { endPageLock, setLockedPage } from "./lockedPage";
import { lockPage } from "./lockPage";
import { endOpenPeriod, openPeriod } from "./openPeriod";
import {
  countUnsent,
  dropPendingFiles,
  holdFiles,
  pendingFiles,
  removeFile,
  sendFiles,
  wereFilesOfOtherLogin,
} from "./pendingFiles";

const HOUR = 60 * 60_000;
const MARK = "TEST-mark-a";
const client = makeQueryClient();
/** Whose cookie the browser has now. */
let browserLogin: string | undefined;

/** What the service got with fetch: the announcements, and the questions about one upload. */
const server =
  vi.fn<
    (address: string, request: RequestInit) => Response | Promise<Response>
  >();

function announcements() {
  return server.mock.calls
    .filter(([address]) => address === "/api/uploads")
    .map(([, request]) => ({
      headers: new Headers(request.headers),
      body: typeof request.body === "string" ? request.body : "",
    }));
}

function keysOfCalls(): (string | null)[] {
  return announcements().map(({ headers }) => headers.get("Idempotency-Key"));
}

function states(): string[] {
  return pendingFiles().map(({ state }) => state);
}

function choose(count: number, loginMark = MARK): void {
  sendFiles(
    Array.from({ length: count }, (_none, index) => ({
      file: new File(["TEST"], `TEST-${String(index + 1)}.pdf`),
      mediaType: "application/pdf",
    })),
    loginMark,
  );
}

/** The answer of GET /api/me. */
function logIn(loginMark: string | undefined): void {
  browserLogin = loginMark;
}

function questions(): number {
  return server.mock.calls.filter(([address]) => address === "/api/me").length;
}

/** Lets all answers arrive, and the time go on. */
async function wait(milliseconds = 0): Promise<void> {
  await vi.advanceTimersByTimeAsync(milliseconds);
}

function newestCall() {
  const call = contentCalls().at(-1);
  if (call === undefined) throw new Error("There was no PUT");
  return call;
}

beforeEach(() => {
  vi.useFakeTimers();
  fakeUploads();
  connectSession({ openPeriod });
  client.setQueryData(READS["/api/me"], { appState: "OPEN" });
  endPageLock();
  logIn(MARK);
  let number = 0;
  server.mockReset();
  server.mockImplementation((address) => {
    if (address === "/api/me") {
      return Response.json({ loginMark: browserLogin });
    }
    if (address !== "/api/uploads") {
      return Response.json({ readingState: "RECEIVING" });
    }
    number += 1;
    return Response.json({ id: `TEST-upload-${String(number)}` });
  });
  vi.stubGlobal("fetch", (address: string, request: RequestInit) =>
    Promise.resolve().then(() => server(address, request)),
  );
});

afterEach(async () => {
  dropPendingFiles();
  await wait();
  vi.useRealTimers();
});

describe("the queue", () => {
  it("FR-20: sends three of four files, and the fourth one after an end", async () => {
    choose(4);
    await wait();
    expect(states()).toEqual(["SENDING", "SENDING", "SENDING", "WAITING"]);
    expect(runningCalls()).toHaveLength(3);
    expect(contentCalls()[0]?.headers.get("X-Docvault-Request")).toBe("1");
    // Each file is announced shortly before it goes, because the service keeps it for one hour only.
    expect(announcements()).toHaveLength(3);
    expect(JSON.parse(announcements()[0]?.body ?? "")).toEqual({
      name: "TEST-1.pdf",
      sizeBytes: 4,
      mediaType: "application/pdf",
    });

    contentCalls()[1]?.answer(200, {});
    await wait();
    expect(states()).toEqual(["SENDING", "SENT", "SENDING", "SENDING"]);
    expect(runningCalls()).toHaveLength(3);
    expect(new Set(keysOfCalls()).size).toBe(4);
  });

  it("a file that the page has refused is in the list, and nothing sends it", async () => {
    const problem = { status: 0, code: "file_empty" };
    const [bad, good] = ["TEST-1.pdf", "TEST-2.pdf"].map(
      (name) => new File(["TEST"], name),
    );
    if (bad === undefined || good === undefined) throw new Error("No file");
    sendFiles(
      [
        { file: bad, problem },
        { file: good, mediaType: "application/pdf" },
      ],
      MARK,
    );
    await wait();
    expect(states()).toEqual(["REFUSED", "SENDING"]);
    expect(pendingFiles()[0]?.problem).toEqual(problem);
    expect(announcements().map(({ body }) => body)).toEqual([
      expect.stringContaining("TEST-2.pdf"),
    ]);
    expect(countUnsent(pendingFiles())).toBe(1);
    // It is no waiting file, so a lock does not start it.
    setLockedPage({ isLocked: true });
    endPageLock();
    await wait();
    expect(announcements()).toHaveLength(1);
  });

  it("only the first request of an import counts as an action of the user", async () => {
    choose(4);
    await wait();
    contentCalls()[0]?.answer(200, {});
    await wait();
    const activity = [...announcements(), ...contentCalls()].map(
      ({ headers }) => headers.get("X-Docvault-Activity"),
    );
    expect(activity).toEqual(["user", ...Array<null>(7).fill(null)]);
  });

  it("an import that must wait counts at no later time", async () => {
    choose(3);
    choose(1);
    await wait();
    contentCalls()[0]?.answer(200, {});
    await wait();
    expect(announcements()).toHaveLength(4);
    expect(announcements()[3]?.headers.has("X-Docvault-Activity")).toBe(false);
  });

  it("a refused file keeps its reason and stops no other one", async () => {
    choose(4);
    await wait();
    contentCalls()[0]?.answer(422, { code: "file_type_refused" });
    await wait();
    expect(states()).toEqual(["REFUSED", "SENDING", "SENDING", "SENDING"]);
    expect(pendingFiles()[0]?.problem?.code).toBe("file_type_refused");
    expect(countUnsent(pendingFiles())).toBe(3);
  });

  it("a removed file stops, and the next one starts", async () => {
    choose(4);
    await wait();
    contentCalls()[0]?.move(2);
    expect(pendingFiles()[0]?.sentBytes).toBe(2);
    removeFile(pendingFiles()[0]?.id ?? "");
    await wait();
    expect(contentCalls()[0]?.isOver).toBe(true);
    expect(states()).toEqual(["SENDING", "SENDING", "SENDING"]);
    expect(runningCalls()).toHaveLength(3);
  });
});

describe("a try that did not work", () => {
  it("FR-20: sends the same content again after a lost connection", async () => {
    choose(1);
    await wait();
    newestCall().move(2);
    newestCall().lose();
    await wait();
    expect(pendingFiles()[0]).toMatchObject({
      state: "LOST",
      sentBytes: 0,
      problem: { code: "network" },
    });
    await wait(999);
    expect(contentCalls()).toHaveLength(1);
    await wait(1);
    expect(contentCalls()).toHaveLength(2);
    expect(newestCall().address).toBe(contentCalls()[0]?.address);
    expect(announcements()).toHaveLength(1);
    expect(pendingFiles()[0]).toMatchObject({ state: "SENDING" });
    expect(pendingFiles()[0]?.problem).toBeUndefined();
  });

  it("repeats a lost announcement with the same key", async () => {
    choose(1);
    server
      .mockImplementationOnce(() => Response.json({ loginMark: MARK }))
      .mockImplementationOnce(() => {
        throw new TypeError("TEST");
      });
    await wait(1000);
    const [first, second] = keysOfCalls();
    expect(second).toBe(first);
    expect(contentCalls()).toHaveLength(1);
    // The person did it once.
    expect(announcements()[1]?.headers.has("X-Docvault-Activity")).toBe(false);
  });

  it("the pauses grow, and never end before the time of the service", async () => {
    choose(1);
    await wait();
    for (const seconds of [1, 2, 4, 8, 16, 30, 30]) {
      const before = contentCalls().length;
      newestCall().lose();
      await wait(seconds * 1000 - 1);
      expect(contentCalls()).toHaveLength(before);
      await wait(1);
      expect(contentCalls()).toHaveLength(before + 1);
    }
    newestCall().answer(
      429,
      { code: "too_many_requests" },
      { "Retry-After": "90" },
    );
    await wait(89_999);
    expect(pendingFiles()[0]?.problem?.retryAfterSeconds).toBe(90);
    expect(runningCalls()).toHaveLength(0);
    await wait(1);
    expect(runningCalls()).toHaveLength(1);
  });

  it("a content that is there already has arrived", async () => {
    choose(1);
    await wait();
    newestCall().lose();
    await wait(1000);
    server.mockImplementationOnce(() =>
      Response.json({ readingState: "STORED" }),
    );
    newestCall().answer(409, { code: "state_conflict" });
    await wait();
    expect(server.mock.lastCall?.[0]).toBe("/api/uploads/TEST-upload-1");
    expect(states()).toEqual(["SENT"]);
  });

  it("a file that changed on the device is refused, and not sent for ever", async () => {
    const file = new File(["TEST"], "TEST-1.pdf");
    vi.spyOn(file, "slice").mockImplementation(() => {
      throw new DOMException("CANARY-name", "NotReadableError");
    });
    sendFiles([{ file, mediaType: "application/pdf" }], MARK);
    await wait();
    newestCall().lose();
    await wait(HOUR);
    expect(states()).toEqual(["REFUSED"]);
    expect(pendingFiles()[0]?.problem?.code).toBe("file_changed");
    expect(contentCalls()).toHaveLength(1);
  });

  it("sends a file again after size_mismatch, but only three times", async () => {
    choose(1);
    await wait();
    for (const seconds of [1, 2, 4]) {
      newestCall().answer(422, { code: "size_mismatch" });
      await wait();
      expect(states()).toEqual(["LOST"]);
      await wait(seconds * 1000);
      expect(states()).toEqual(["SENDING"]);
    }
    expect(new Set(contentCalls().map(({ address }) => address)).size).toBe(1);
    newestCall().answer(422, { code: "size_mismatch" });
    await wait(HOUR);
    expect(states()).toEqual(["REFUSED"]);
    expect(pendingFiles()[0]?.problem?.code).toBe("size_mismatch");
    expect(contentCalls()).toHaveLength(4);
  });

  it("does not send a changed file again after size_mismatch", async () => {
    const file = new File(["TEST"], "TEST-1.pdf");
    vi.spyOn(file, "slice").mockImplementation(() => {
      throw new DOMException("CANARY-name", "NotReadableError");
    });
    sendFiles([{ file, mediaType: "application/pdf" }], MARK);
    await wait();
    newestCall().answer(422, { code: "size_mismatch" });
    await wait(HOUR);
    expect(pendingFiles()[0]?.problem?.code).toBe("file_changed");
    expect(contentCalls()).toHaveLength(1);
  });
});

describe("a service that is not ready", () => {
  it("waits longer each time, up to five minutes", async () => {
    choose(1);
    await wait();
    for (const seconds of [5, 10, 20, 40, 80, 160, 300, 300]) {
      const before = contentCalls().length;
      newestCall().answer(503, { code: "service_unavailable" });
      await wait();
      expect(pendingFiles()[0]).toMatchObject({
        state: "LOST",
        problem: { code: "service_unavailable" },
      });
      await wait(seconds * 1000 - 1);
      expect(contentCalls()).toHaveLength(before);
      await wait(1);
      expect(contentCalls()).toHaveLength(before + 1);
    }
    newestCall().answer(
      503,
      { code: "service_unavailable" },
      { "Retry-After": "900" },
    );
    await wait(899_999);
    expect(runningCalls()).toHaveLength(0);
    await wait(1);
    expect(runningCalls()).toHaveLength(1);
  });

  it("another file goes in the meantime, and never more than three", async () => {
    choose(4);
    await wait();
    contentCalls()[0]?.answer(503, { code: "service_unavailable" });
    await wait();
    expect(states()).toEqual(["LOST", "SENDING", "SENDING", "SENDING"]);
    await wait(5000);
    expect(states()).toEqual(["WAITING", "SENDING", "SENDING", "SENDING"]);
    contentCalls()[1]?.answer(200, {});
    await wait();
    expect(states()).toEqual(["SENDING", "SENT", "SENDING", "SENDING"]);
  });

  it("the unlock starts the file at once", async () => {
    choose(1);
    await wait();
    newestCall().answer(503, { code: "service_unavailable" });
    await wait();
    lockPage(client, "USER_LOCK");
    await wait();
    expect(states()).toEqual(["WAITING"]);
    endPageLock();
    await wait();
    expect(states()).toEqual(["SENDING"]);
    newestCall().answer(503, { code: "service_unavailable" });
    await wait(5000);
    expect(runningCalls()).toHaveLength(1);
  });
});

describe("a long pause of the service", () => {
  function answerAll(retryAfter: string): void {
    for (const call of runningCalls()) {
      call.answer(
        429,
        { code: "too_many_requests" },
        { "Retry-After": retryAfter },
      );
    }
  }

  it("three files that wait an hour for room do not stop the fourth one", async () => {
    choose(4);
    await wait();
    answerAll("3600");
    await wait();
    expect(states()).toEqual(["LOST", "LOST", "LOST", "SENDING"]);
    newestCall().answer(200, {});
    await wait(HOUR - 1);
    expect(runningCalls()).toHaveLength(0);
    await wait(1);
    expect(states()).toEqual(["SENDING", "SENDING", "SENDING", "SENT"]);
  });

  it("keeps the real wait, which can be longer than Retry-After", async () => {
    choose(1);
    await wait();
    // Its own 5, 10, 20 and 40 seconds are shorter than the 60 of the service, and 80 and 160 are longer.
    for (const seconds of [60, 60, 60, 60, 80, 160]) {
      const before = contentCalls().length;
      newestCall().answer(
        429,
        { code: "too_many_requests" },
        { "Retry-After": "60" },
      );
      await wait();
      expect(pendingFiles()[0]).toMatchObject({
        state: "LOST",
        restSeconds: seconds,
      });
      await wait(seconds * 1000 - 1);
      expect(contentCalls()).toHaveLength(before);
      await wait(1);
      expect(contentCalls()).toHaveLength(before + 1);
      expect(pendingFiles()[0]?.restSeconds).toBeUndefined();
    }
  });

  it("a pause of 30 seconds keeps the place", async () => {
    choose(4);
    await wait();
    answerAll("30");
    await wait();
    expect(states()).toEqual(["LOST", "LOST", "LOST", "WAITING"]);
  });

  it("the unlock begins with short pauses, also for a file that ran at the lock", async () => {
    choose(1);
    await wait();
    for (const seconds of [5, 10]) {
      newestCall().answer(503, { code: "service_unavailable" });
      await wait(seconds * 1000);
    }
    expect(runningCalls()).toHaveLength(1);
    lockPage(client, "USER_LOCK");
    await wait();
    endPageLock();
    await wait();
    newestCall().answer(503, { code: "service_unavailable" });
    await wait(4999);
    expect(runningCalls()).toHaveLength(0);
    await wait(1);
    expect(runningCalls()).toHaveLength(1);
  });
});

it("a new unlock while the vault is open: the files that run stop, and go again after it", async () => {
  choose(4);
  await wait();
  contentCalls()[0]?.answer(200, {});
  await wait();
  const end = holdFiles();
  await wait();
  expect(states()).toEqual(["SENT", "WAITING", "WAITING", "WAITING"]);
  expect(runningCalls()).toEqual([]);
  // The page knows the new session before the hold ends.
  endPageLock();
  await wait(60_000);
  expect(runningCalls()).toEqual([]);

  end();
  await wait();
  expect(states()).toEqual(["SENT", "SENDING", "SENDING", "SENDING"]);
  // The same uploads: no file is announced again.
  expect(announcements()).toHaveLength(4);
});

describe("NFR-11: a tab that wakes up before it hears of another login", () => {
  /** An answer of the service that comes later. */
  function answerLater(body: object, milliseconds: number): void {
    server.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          setTimeout(() => {
            resolve(Response.json(body));
          }, milliseconds);
        }),
    );
  }

  it("asks again before the try, and sends nothing", async () => {
    choose(1);
    await wait();
    newestCall().answer(503, { code: "service_unavailable" });
    await wait();
    // No message has come, only the timer.
    logIn("TEST-mark-b");
    const before = [announcements().length, contentCalls().length];
    await wait(5000);
    expect(pendingFiles()).toEqual([]);
    expect(wereFilesOfOtherLogin()).toBe(true);
    expect([announcements().length, contentCalls().length]).toEqual(before);
  });

  it("an answer counts for less than 5 seconds", async () => {
    choose(3);
    await wait();
    const before = questions();
    await wait(4999);
    choose(1);
    newestCall().answer(200, {});
    await wait();
    expect(questions()).toBe(before);
    await wait(1);
    contentCalls()[0]?.answer(200, {});
    choose(1);
    await wait();
    expect(questions()).toBe(before + 1);
  });

  it("an answer that is old when it arrives does not count", async () => {
    answerLater({ loginMark: MARK }, 6000);
    choose(1);
    await wait(5999);
    logIn("TEST-mark-b");
    await wait(1);
    expect(pendingFiles()).toEqual([]);
    expect(announcements()).toHaveLength(0);
  });

  it("says that a file is not sent after three answers that came too late", async () => {
    for (let time = 0; time < 3; time += 1) {
      answerLater({ loginMark: MARK }, 6000);
    }
    choose(1);
    await wait(17_999);
    expect(states()).toEqual(["SENDING"]);
    await wait(1);
    expect(states()).toEqual(["LOST"]);
    expect(pendingFiles()[0]?.problem?.code).toBe("network");
    expect(questions()).toBe(3);
    expect(announcements()).toHaveLength(0);
    // The line is fast again.
    await wait(1000);
    expect(states()).toEqual(["SENDING"]);
    expect(announcements()).toHaveLength(1);
  });

  it("one file that hears of another login ends all files", async () => {
    choose(6);
    await wait();
    contentCalls()[0]?.answer(200, {});
    contentCalls()[1]?.answer(422, { code: "file_type_refused" });
    await wait(5000);
    expect(states()).toEqual([
      "SENT",
      "REFUSED",
      "SENDING",
      "SENDING",
      "SENDING",
      "WAITING",
    ]);
    // Only this one asks. The other two are on their way, and no message has come.
    newestCall().lose();
    logIn("TEST-mark-b");
    await wait(1000);
    expect(pendingFiles()).toEqual([]);
    expect(wereFilesOfOtherLogin()).toBe(true);
    expect(runningCalls()).toEqual([]);
    await wait(HOUR);
    expect(announcements()).toHaveLength(5);
  });

  it("asks again after the question about an old upload", async () => {
    choose(1);
    await wait();
    vi.setSystemTime(Date.now() + HOUR);
    newestCall().lose();
    await wait();
    await wait(999);
    server.mockImplementationOnce(() => Response.json({ loginMark: MARK }));
    answerLater({ readingState: "RECEIVING" }, 5000);
    await wait(1);
    logIn("TEST-mark-b");
    await wait(5000);
    expect(server).toHaveBeenCalledWith(
      "/api/uploads/TEST-upload-1",
      expect.anything(),
    );
    expect(pendingFiles()).toEqual([]);
    expect(announcements()).toHaveLength(1);
  });
});

describe("NFR-11: another person logs in in another tab", () => {
  it("the page can say that files were removed, until the next choice or a logout", async () => {
    choose(1);
    await wait();
    expect(wereFilesOfOtherLogin()).toBe(false);
    logIn("TEST-mark-b");
    choose(1, "TEST-mark-b");
    expect(wereFilesOfOtherLogin()).toBe(true);
    choose(1, "TEST-mark-b");
    expect(wereFilesOfOtherLogin()).toBe(false);
    choose(1);
    expect(wereFilesOfOtherLogin()).toBe(true);
    dropPendingFiles();
    expect(wereFilesOfOtherLogin()).toBe(false);
    // Nothing was there, so nothing was removed.
    choose(1, "TEST-mark-b");
    expect(wereFilesOfOtherLogin()).toBe(false);
  });

  /** Three files wait at the lock. One is refused. */
  async function lockWithFiles(): Promise<void> {
    choose(4);
    await wait();
    contentCalls()[0]?.answer(422, { code: "file_type_refused" });
    await wait();
    lockPage(client, "OTHER_TAB");
    await wait();
    expect(states()).toEqual(["REFUSED", "WAITING", "WAITING", "WAITING"]);
  }

  it.each(["TEST-mark-b", undefined])(
    "with the mark %s, no file goes and all are dropped",
    async (loginMark) => {
      await lockWithFiles();
      const before = [announcements().length, contentCalls().length];
      logIn(loginMark);
      endPageLock();
      await wait(HOUR);
      expect(pendingFiles()).toEqual([]);
      expect([announcements().length, contentCalls().length]).toEqual(before);
    },
  );

  it("each announcement says whose file it is", async () => {
    choose(2);
    await wait();
    expect(
      announcements().map(({ headers }) => headers.get("X-Docvault-Login")),
    ).toEqual([MARK, MARK]);
  });

  /** The login changes after the answer of GET /api/me, so only the service sees it. */
  it("after a refusal for another login, all files are dropped and none goes again", async () => {
    choose(4);
    await wait();
    contentCalls()[0]?.answer(422, { code: "file_type_refused" });
    await wait();
    expect(states()).toEqual(["REFUSED", "SENDING", "SENDING", "SENDING"]);
    const answers = server.getMockImplementation();
    server.mockImplementation((address, request) =>
      address === "/api/uploads"
        ? Response.json(
            { code: "other_login" },
            {
              status: 409,
              headers: { "Content-Type": "application/problem+json" },
            },
          )
        : (answers?.(address, request) ?? Response.error()),
    );
    choose(2);
    contentCalls()[1]?.answer(200, {});
    await wait();
    expect(pendingFiles()).toEqual([]);
    expect(wereFilesOfOtherLogin()).toBe(true);
    expect(runningCalls()).toHaveLength(0);
    const before = [announcements().length, contentCalls().length];
    expect(before).toEqual([5, 4]);
    endPageLock();
    await wait(HOUR);
    expect([announcements().length, contentCalls().length]).toEqual(before);
  });

  it("files without a mark of their owner go nowhere", async () => {
    logIn(undefined);
    const file = new File(["TEST"], "TEST-1.pdf");
    sendFiles([{ file, mediaType: "application/pdf" }], undefined);
    await wait(HOUR);
    expect(pendingFiles()).toEqual([]);
    expect(announcements()).toHaveLength(0);
  });

  it("files without a mark do not stand beside older ones without a mark", async () => {
    const file = new File(["TEST"], "TEST-1.pdf");
    for (let time = 0; time < 2; time += 1) {
      sendFiles([{ file, mediaType: "application/pdf" }], undefined);
      expect(pendingFiles()).toHaveLength(1);
    }
    await wait(HOUR);
    expect(pendingFiles()).toEqual([]);
    expect(announcements()).toHaveLength(0);
  });

  it("files without a mark go nowhere, also if the browser has a login", async () => {
    const file = new File(["TEST"], "TEST-1.pdf");
    sendFiles([{ file, mediaType: "application/pdf" }], undefined);
    await wait(HOUR);
    expect(pendingFiles()).toEqual([]);
    expect(announcements()).toHaveLength(0);
  });

  it("waits for the answer before it sends", async () => {
    await lockWithFiles();
    let answer: (response: Response) => void = () => undefined;
    vi.stubGlobal(
      "fetch",
      () =>
        new Promise<Response>((resolve) => {
          answer = resolve;
        }),
    );
    const before = contentCalls().length;
    endPageLock();
    await wait(9000);
    expect(contentCalls()).toHaveLength(before);
    answer(Response.json({ loginMark: "TEST-mark-b" }));
    await wait();
    expect(pendingFiles()).toEqual([]);
    expect(contentCalls()).toHaveLength(before);
  });

  it("an answer from before the unlock does not count", async () => {
    await lockWithFiles();
    const before = contentCalls().length;
    // The question of the first unlock is on its way when the other person unlocks.
    endPageLock();
    logIn("TEST-mark-b");
    server.mockImplementationOnce(() => {
      endPageLock();
      return Response.json({ loginMark: MARK });
    });
    await wait();
    expect(pendingFiles()).toEqual([]);
    expect(contentCalls()).toHaveLength(before);
  });

  it("an unlock while the page is open drops the files too", async () => {
    choose(4);
    await wait();
    logIn("TEST-mark-b");
    endPageLock();
    await wait();
    expect(pendingFiles()).toEqual([]);
    expect(runningCalls()).toHaveLength(0);
    expect(announcements()).toHaveLength(3);
  });

  it("without an answer, a refused file is dropped, and a waiting one asks again", async () => {
    await lockWithFiles();
    server.mockImplementationOnce(() => {
      throw new TypeError("TEST");
    });
    endPageLock();
    await wait();
    expect(states()).toEqual(["REFUSED", "LOST", "LOST", "LOST"]);
    logIn("TEST-mark-b");
    await wait(1000);
    expect(pendingFiles()).toEqual([]);

    choose(1, "TEST-mark-b");
    await wait();
    newestCall().answer(422, { code: "file_type_refused" });
    await wait();
    server.mockImplementationOnce(() => {
      throw new TypeError("TEST");
    });
    endPageLock();
    await wait();
    expect(pendingFiles()).toEqual([]);
  });

  it("all files share one question", async () => {
    await lockWithFiles();
    const before = questions();
    endPageLock();
    await wait();
    expect(states()).toEqual(["REFUSED", "SENDING", "SENDING", "SENDING"]);
    expect(questions()).toBe(before + 1);
  });

  it("the files of the next login do not stand beside the old ones", async () => {
    choose(1);
    await wait();
    logIn("TEST-mark-b");
    choose(1, "TEST-mark-b");
    await wait();
    expect(states()).toEqual(["SENDING"]);
    expect(runningCalls()).toHaveLength(1);
  });
});

describe("a lock", () => {
  it("NFR-67: stops all files, and after the unlock they go on by themselves", async () => {
    choose(4);
    await wait();
    contentCalls()[0]?.answer(200, {});
    await wait();
    contentCalls()[1]?.move(3);
    lockPage(client, "USER_LOCK");
    expect(runningCalls()).toHaveLength(0);
    await wait(HOUR / 2);
    // The sent one is data of the vault now.
    expect(states()).toEqual(["WAITING", "WAITING", "WAITING"]);
    expect(pendingFiles().map(({ sentBytes }) => sentBytes)).toEqual([0, 0, 0]);
    expect(countUnsent(pendingFiles())).toBe(3);
    expect(contentCalls()).toHaveLength(4);

    endPageLock();
    await wait();
    expect(states()).toEqual(["SENDING", "SENDING", "SENDING"]);
    // The same uploads, and nobody clicked.
    expect(announcements()).toHaveLength(4);
    const again = contentCalls().slice(4);
    expect(again.map(({ address }) => address)).toEqual(
      contentCalls()
        .slice(1, 4)
        .map(({ address }) => address),
    );
  });

  it("ends the pause of a lost file too", async () => {
    choose(1);
    await wait();
    newestCall().lose();
    await wait();
    lockPage(client, "OTHER_TAB");
    await wait(HOUR / 2);
    expect(states()).toEqual(["WAITING"]);
    expect(contentCalls()).toHaveLength(1);
  });

  it("announces a file again when the service has deleted the old upload", async () => {
    choose(1);
    await wait();
    lockPage(client, "USER_LOCK");
    await wait(HOUR);
    endPageLock();
    await wait();
    const [first, second] = keysOfCalls();
    expect(second).toBeDefined();
    expect(second).not.toBe(first);
    expect(newestCall().address).toBe("/api/uploads/TEST-upload-2/content");
  });

  it("asks for an old upload before it announces the file again", async () => {
    choose(1);
    await wait();
    // The content arrives, but the lock is faster than the answer.
    lockPage(client, "USER_LOCK");
    await wait(HOUR);
    server
      .mockImplementationOnce(() => Response.json({ loginMark: MARK }))
      .mockImplementationOnce(() => Response.json({ readingState: "READ" }));
    endPageLock();
    await wait();
    expect(states()).toEqual(["SENT"]);
    expect(announcements()).toHaveLength(1);
    expect(contentCalls()).toHaveLength(1);
  });

  it("announces it again also when the hour ends during the call", async () => {
    choose(1);
    await wait();
    for (let minute = 0; minute < 60; minute += 1) {
      newestCall().move(1);
      await wait(60_000);
    }
    newestCall().answer(404, { code: "not_found" });
    await wait();
    expect(announcements()).toHaveLength(2);
    expect(states()).toEqual(["SENDING"]);
    // A young one was deleted by a person.
    newestCall().answer(404, { code: "not_found" });
    await wait();
    expect(states()).toEqual(["REFUSED"]);
  });

  it("a page that the browser keeps for Back sends nothing", async () => {
    choose(4);
    await wait();
    // The steps of clearPage, without a lock.
    setLockedPage({ isLocked: false, isAway: true });
    endOpenPeriod();
    await wait(HOUR);
    expect(runningCalls()).toHaveLength(0);
    expect(contentCalls()).toHaveLength(3);
    expect(states()).toEqual(["WAITING", "WAITING", "WAITING", "WAITING"]);
  });

  it("a logout drops all files", async () => {
    choose(4);
    await wait();
    dropPendingFiles();
    expect(runningCalls()).toHaveLength(0);
    endPageLock();
    await wait(HOUR);
    expect(pendingFiles()).toEqual([]);
    expect(contentCalls()).toHaveLength(3);
  });
});

it("NFR-67: the name of a file is only in the body of its announcement", async () => {
  const lines = watchConsole();
  const file = new File(["TEST"], "CANARY-name.pdf");
  sendFiles([{ file, mediaType: "application/pdf" }], MARK);
  await wait();
  newestCall().lose();
  await wait(1000);
  newestCall().answer(500, { code: "internal_error", detail: "CANARY-name" });
  await wait();
  const [announcement] = announcements();
  expect(announcement?.body).toContain("CANARY-name");
  const seen = () => [
    ...storedTexts(),
    ...server.mock.calls.map(([address]) => address),
    ...contentCalls().map(({ address }) => address),
    ...[...announcements(), ...contentCalls()].flatMap(({ headers }) => [
      ...headers.values(),
    ]),
    JSON.stringify(pendingFiles()[0]?.problem),
    document.title,
    window.location.href,
  ];
  expect(seen().join("\n")).not.toContain("CANARY-");
  // The search finds a name at each of these places.
  for (const plant of [
    () => {
      store("local", "TEST-key", "CANARY-planted");
    },
    () => {
      store("session", "CANARY-planted", "TEST");
    },
    () => {
      void server("/api/CANARY-planted", {});
    },
    () => {
      window.history.replaceState(null, "", "/#CANARY-planted");
    },
  ]) {
    plant();
    expect(seen().join("\n")).toContain("CANARY-planted");
    clearStorages();
    server.mockClear();
    window.history.replaceState(null, "", "/");
    expect(seen().join("\n")).not.toContain("CANARY-");
  }
  expect(lines).toEqual([]);
});
