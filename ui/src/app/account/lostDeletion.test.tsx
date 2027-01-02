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
import { endPageLock } from "../../session/lockedPage";
import {
  dropDeletionEnd,
  dropReturnPath,
  dropStartReason,
  keepNewLogin,
  readDeletionEnd,
} from "../../session/returnPath";
import {
  account,
  ASK,
  asked,
  button,
  CANCEL,
  fake,
  LOST,
  openApp,
  PLANNED,
  pressButton,
  refusal,
  RUNNING,
  startAccount,
  typeWord,
  untilOn,
} from "../../test/fakeAccount";
import { confirmWith, VAULT_CODE } from "../../test/fakeSetup";
import { openPath } from "../browserPage";
import { loadShell } from "../shell/loadShell";

// The whole app with its reactions to the codes of the service: after a deletion, the login ends, and then the
// page of the account is gone.

vi.mock("../browserPage", { spy: true });

const NOW = "Delete my account";
const LATER = "Delete my account in 7 days";
const STOP = "Cancel the deletion";
const NO_ANSWER = "The app got no answer.";
const POSSIBLY = "Your account is possibly deleted.";
const RUNS = "The deletion runs. It cannot be stopped.";

beforeAll(async () => {
  await loadShell();
  await import("./account");
});

beforeEach(() => {
  startAccount();
  dropDeletionEnd();
  vi.stubGlobal("scrollTo", vi.fn());
  vi.mocked(openPath)
    .mockReset()
    .mockImplementation(() => undefined);
});

afterEach(() => {
  cleanup();
  act(endPageLock);
  dropReturnPath();
  dropStartReason();
  dropDeletionEnd();
});

/** Without the live regions: they keep what was read out before. */
function pageText(): string {
  return screen.getByRole("main").textContent;
}

/** The service has deleted the login, or the login has ended by itself. The page cannot see which one. */
function endLogin(): void {
  const ended = refusal("login_required", 401);
  let isTold = false;
  fake.answers["GET /api/account"] = ended;
  fake.answers["GET /api/me"] = () => {
    const first = isTold ? { appState: "ANONYMOUS", roles: [] } : ended;
    isTold = true;
    return first;
  };
}

/** What a poll does when it hears something new. */
async function askAgain(): Promise<void> {
  await act(() => fake.client.invalidateQueries());
}

async function deleteNow(): Promise<void> {
  await openApp();
  fireEvent.click(
    await screen.findByRole("button", { name: "Go on to delete" }),
  );
  await screen.findByRole("textbox", { name: "Type DELETE to confirm" });
  typeWord("DELETE");
  await untilOn(NOW);
  pressButton(NOW);
  await confirmWith(VAULT_CODE);
}

async function deleteLater(): Promise<void> {
  account("LOCKED");
  keepNewLogin("ASKED");
  await openApp();
  await screen.findByRole("textbox", { name: "Type DELETE to confirm" });
  typeWord("DELETE");
  await untilOn(LATER);
  pressButton(LATER);
}

async function cancel(): Promise<void> {
  account("CLOSING", PLANNED);
  await openApp();
  await screen.findByRole("button", { name: STOP });
  await untilOn(STOP);
  pressButton(STOP);
}

/** From now on, nobody can say what the account is. */
function loseAll(): string {
  fake.answers["GET /api/account"] = LOST;
  return LOST;
}

describe("a deletion with a key has no answer, and then the login ends", () => {
  it("at once: the welcome page says that the account can be gone", async () => {
    fake.answers[ASK] = () => {
      endLogin();
      return LOST;
    };
    await deleteNow();
    await screen.findByText(POSSIBLY);
    expect(pageText()).toContain("It can also have ended by itself.");
    expect(pageText()).not.toContain("Your login ended.");
    expect(asked()).toEqual([ASK]);
    expect(readDeletionEnd()).toBeNull();
  });

  it("after the person looks again", async () => {
    fake.answers[ASK] = loseAll;
    await deleteNow();
    await screen.findByText(NO_ANSWER);
    endLogin();
    pressButton("Look again");
    await screen.findByText(POSSIBLY);
  });

  it("after a poll", async () => {
    fake.answers[ASK] = loseAll;
    await deleteNow();
    await screen.findByText(NO_ANSWER);
    endLogin();
    await askAgain();
    await screen.findByText(POSSIBLY);
  });

  it("after the account was still there", async () => {
    fake.answers[ASK] = LOST;
    await deleteNow();
    await screen.findByText("Your account is still there.");
    expect(pageText()).toContain("it can still start");
    endLogin();
    pressButton("Look again");
    await screen.findByText(POSSIBLY);
  });

  it("after the service has said that the deletion runs", async () => {
    fake.answers[ASK] = loseAll;
    await deleteNow();
    await screen.findByText(NO_ANSWER);
    account("CLOSING", RUNNING);
    await askAgain();
    await screen.findByText(RUNS);
    endLogin();
    await askAgain();
    await screen.findByText("Your account is deleted.");
  });
});

describe("only the login has ended", () => {
  it("before the request with a key: nothing was deleted", async () => {
    fake.answers[ASK] = () => {
      endLogin();
      return refusal("login_required", 401);
    };
    await deleteNow();
    await screen.findByText("Your login ended.");
    expect(pageText()).not.toContain(POSSIBLY);
  });

  it("after a request without a key: the account stays for 7 days", async () => {
    fake.answers[ASK] = () => {
      endLogin();
      return LOST;
    };
    await deleteLater();
    await screen.findByText("Your login ended.");
    expect(pageText()).not.toContain(POSSIBLY);
  });
});

describe("the page hears how a lost deletion ended", () => {
  it("it runs: the page speaks of no cancel", async () => {
    fake.answers[ASK] = loseAll;
    await deleteNow();
    await screen.findByText(NO_ANSWER);
    account("CLOSING", RUNNING);
    await askAgain();
    await screen.findByText(RUNS);
    expect(pageText()).not.toContain(NO_ANSWER);
    expect(pageText()).not.toContain("before you cancelled");
    expect(screen.queryByRole("button", { name: "Look again" })).toBeNull();
  });

  it("it is planned: the old message goes, and does not come back", async () => {
    fake.answers[ASK] = loseAll;
    await deleteLater();
    await screen.findByText(NO_ANSWER);
    account("CLOSING", PLANNED);
    await askAgain();
    await screen.findByText("Your account is deleted on 08.01.1970.");
    expect(pageText()).not.toContain(NO_ANSWER);
    // Another device cancels it.
    account("LOCKED");
    await askAgain();
    await screen.findByRole("heading", { level: 3, name: NOW });
    expect(pageText()).not.toContain(NO_ANSWER);
  });
});

describe("the answer to a cancel is lost", () => {
  it.each(["Look again", "a poll"])(
    "and it has worked: %s says that it is cancelled",
    async (way) => {
      fake.answers[CANCEL] = loseAll;
      await cancel();
      await screen.findByText(NO_ANSWER);
      expect(button(STOP)).toBeTruthy();
      account("LOCKED");
      if (way === "Look again") pressButton(way);
      else await askAgain();
      await screen.findByText("The deletion is cancelled. Your account stays.");
      await screen.findByRole("heading", { level: 3, name: NOW });
      expect(pageText()).not.toContain("If you still want it");
      expect(readDeletionEnd()).toBeNull();
      expect(asked()).toEqual([CANCEL]);
    },
  );

  it("and the login ends: the account can be gone", async () => {
    fake.answers[CANCEL] = loseAll;
    await cancel();
    await screen.findByText(NO_ANSWER);
    endLogin();
    pressButton("Look again");
    await screen.findByText(POSSIBLY);
  });

  it("and it is still planned: then an end of the login is only that", async () => {
    fake.answers[CANCEL] = LOST;
    await cancel();
    await screen.findByText("The deletion is still planned.");
    endLogin();
    await askAgain();
    await screen.findByText("Your login ended.");
    expect(pageText()).not.toContain(POSSIBLY);
  });
});
