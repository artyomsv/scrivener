import { act, cleanup, screen } from "@testing-library/react";
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  onTestFinished,
  vi,
} from "vitest";
import { pollNow } from "../api/changes";
import { keys, READS } from "../api/queryKeys";
import { endPageLock } from "../session/lockedPage";
import { pendingFiles, sendFiles } from "../session/pendingFiles";
import {
  dropReturnPath,
  dropStartReason,
  readStartReason,
  takeReturnPath,
} from "../session/returnPath";
import {
  account,
  ACTIVE,
  fake,
  openApp,
  PATH,
  refusal,
  settle,
  startAccount,
} from "../test/fakeAccount";
import { loadAgain, openPath } from "./browserPage";
import { logOut } from "./logOut";
import { RETURN_PATHS } from "./pages";
import { loadShell } from "./shell/loadShell";
import { watchServer } from "./watchServer";

// The whole app in the old tab, while another tab logs out. The old tab hears of it in two ways: its own question
// to the service, and the message of the other tab. Each order must give the same sentence.

vi.mock("./browserPage", { spy: true });

const ENDED = "Your login ended.";
const MARK = "TEST-mark";
const MESSAGE = { type: "logged-out" };
const NEXT_POLL = "GET /api/changes?after=TEST-1";
let otherTab: BroadcastChannel;
/** So many questions to the service have got "login_required". The browser writes each one to the console. */
let refused = 0;

beforeAll(async () => {
  await loadShell();
  await import("./account/account");
});

beforeEach(() => {
  startAccount();
  refused = 0;
  vi.stubGlobal("scrollTo", vi.fn());
  vi.mocked(openPath).mockReset().mockReturnValue(undefined);
  vi.mocked(loadAgain).mockReset().mockReturnValue(undefined);
  otherTab = new BroadcastChannel("docvault");
});

afterEach(() => {
  otherTab.close();
  cleanup();
  act(endPageLock);
  dropReturnPath();
  dropStartReason();
});

function endLogin(): void {
  const ended = refusal("login_required", 401);
  fake.answers["GET /api/me"] = { appState: "ANONYMOUS", roles: [] };
  const refuse = () => {
    refused += 1;
    return ended;
  };
  fake.answers["GET /api/account"] = refuse;
  fake.answers[NEXT_POLL] = refuse;
}

/** Each way in which the old tab itself asks the service. */
const QUESTIONS: Readonly<Record<string, () => unknown>> = {
  // For example the first poll, which makes all data old. This answer is no error: it says "ANONYMOUS".
  "GET /api/me": () =>
    fake.client.invalidateQueries({ queryKey: READS["/api/me"] }),
  "the page of the account at a focus": () =>
    window.dispatchEvent(new Event("visibilitychange")),
  "a poll": pollNow,
};
const ALL = Object.keys(QUESTIONS);

async function ask(question: string): Promise<void> {
  await act(async () => {
    await QUESTIONS[question]?.();
  });
  await settle();
}

async function hearMessage(): Promise<void> {
  otherTab.postMessage(MESSAGE);
  await settle();
}

/** P27 of a person who is logged in, with data in each store of the page. */
async function openOldTab(): Promise<void> {
  const login = { loginMark: MARK, email: "CANARY-a@example.invalid" };
  account("LOCKED", { ...ACTIVE, note: "CANARY-account" }, login);
  const changes = {
    cursor: "TEST-1",
    reset: false,
    appState: "LOCKED",
    items: [],
  };
  fake.answers["GET /api/changes"] = changes;
  fake.answers[NEXT_POLL] = changes;
  await openApp();
  await screen.findByRole("heading", { level: 3, name: "Delete my account" });
  onTestFinished(watchServer(fake.client));
  await settle();
  fake.client.setQueryData(keys.jobs(), "CANARY-job");
  const file = new File(["TEST"], "CANARY-1.pdf");
  sendFiles([{ file, mediaType: "application/pdf" }], MARK);
  expect(pendingFiles()).toHaveLength(1);
}

/** What the page, its stores and its caches still hold of the person. */
function expectNoData(): void {
  const cached = fake.client.getQueryCache().getAll();
  const data = cached.map(({ state }) => state.data);
  expect.soft(JSON.stringify(data)).not.toContain("CANARY");
  expect.soft(pendingFiles()).toEqual([]);
  expect.soft(document.documentElement.textContent).not.toContain("CANARY");
}

describe("a logout in another tab", () => {
  it.each(ALL)("is seen by %s, and then the message comes", async (way) => {
    await openOldTab();
    endLogin();
    await ask(way);
    expect.soft(screen.queryByText(ENDED)).not.toBeNull();
    await hearMessage();
    expect.soft(screen.queryByText(ENDED)).not.toBeNull();
    // This page says it, so it is not loaded again.
    expect(openPath).not.toHaveBeenCalled();
    expect(loadAgain).not.toHaveBeenCalled();
    expect(refused).toBe(way === "GET /api/me" ? 0 : 1);
    expectNoData();
    // This tab cannot know that it was a logout, so the path stays as at each end of a login (part 08, section 2.3).
    expect(takeReturnPath(RETURN_PATHS)).toBe(PATH);
  });

  it.each(ALL)("is told by a message, and then seen by %s", async (way) => {
    await openOldTab();
    await hearMessage();
    expect(openPath).toHaveBeenCalledExactlyOnceWith("/welcome");
    // The browser loads the welcome page now, and the old page still gets its answers.
    endLogin();
    await ask(way);
    // The next page reads this, and nothing else.
    expect.soft(readStartReason()).toBe("LOGIN_ENDED");
    expect.soft(takeReturnPath(RETURN_PATHS)).toBeNull();
    // A page that is being left does not poll, so it hears of no end here. It holds its data of the login, but
    // not of the vault, until the browser replaces it.
    if (way === "a poll") expect(refused).toBe(0);
    else expectNoData();
  });

  it("is told by a message: a question on its way is stopped, and not asked again", async () => {
    await openOldTab();
    const slow = vi.fn(() => new Promise(() => undefined));
    fake.answers["GET /api/account"] = slow;
    act(() => void QUESTIONS["the page of the account at a focus"]?.());
    await settle();
    expect(slow).toHaveBeenCalledOnce();
    endLogin();
    await hearMessage();
    expect(openPath).toHaveBeenCalledExactlyOnceWith("/welcome");
    expect(refused).toBe(0);
  });
});

it.each(["GET /api/me", "the page of the account at a focus"])(
  "a logout in this tab keeps its own reason when %s sees the end first",
  async (way) => {
    await openOldTab();
    act(() => {
      logOut(fake.client);
    });
    endLogin();
    await ask(way);
    expect.soft(readStartReason()).toBe("LOGGED_OUT");
    expect.soft(takeReturnPath(RETURN_PATHS)).toBeNull();
  },
);

it("a first visit without a login says nothing of an end", async () => {
  endLogin();
  await openApp();
  await screen.findByRole("link", { name: "Log in" });
  await hearMessage();
  await ask("GET /api/me");
  expect(screen.queryByText(ENDED)).toBeNull();
  expect(readStartReason()).toBeNull();
  expect(openPath).not.toHaveBeenCalled();
});
