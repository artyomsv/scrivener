import { act, cleanup, fireEvent, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { keys } from "../../api/queryKeys";
import { lockedPage, endPageLock } from "../../session/lockedPage";
import { pendingFiles, sendFiles } from "../../session/pendingFiles";
import {
  dropDeletionEnd,
  dropReturnPath,
  dropStartReason,
  keepNewLogin,
  keepReturnPath,
  readStartReason,
  takeReturnPath,
} from "../../session/returnPath";
import { tellTabs } from "../../session/tabMessages";
import {
  account,
  ACTIVE,
  ASK,
  asked,
  button,
  fake,
  LOST,
  openAccount,
  PLANNED,
  pressButton,
  refusal,
  RUNNING,
  settle,
  startAccount,
  typeWord,
  untilOn,
} from "../../test/fakeAccount";
import { CHECK, confirmWith, VAULT_CODE } from "../../test/fakeSetup";
import { openPath } from "../browserPage";
import { RETURN_PATHS } from "../pages";

vi.mock("../browserPage", { spy: true });
vi.mock("../../session/tabMessages", { spy: true });

const NOW = "Delete my account";
const LATER = "Delete my account in 7 days";
const LOGOUT = "/api/auth/logout";
const DOCUMENT = "/documents/00000000-0000-4000-8000-000000000000";
const UUID = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/;

beforeEach(() => {
  startAccount();
  vi.mocked(openPath)
    .mockReset()
    .mockImplementation(() => undefined);
  vi.mocked(tellTabs).mockClear();
});

afterEach(() => {
  cleanup();
  act(endPageLock);
  dropReturnPath();
  dropStartReason();
  dropDeletionEnd();
});

/** The form of the way with a key. */
async function openForm(): Promise<void> {
  await openAccount();
  fireEvent.click(
    await screen.findByRole("button", { name: "Go on to delete" }),
  );
  await screen.findByRole("textbox", { name: "Type DELETE to confirm" });
}

/** The form of the way without a key. The person has just logged in again. */
async function openLaterForm(): Promise<void> {
  account("LOCKED");
  keepNewLogin("ASKED");
  await openAccount();
  await screen.findByRole("textbox");
}

async function pressLater(): Promise<void> {
  typeWord("DELETE");
  await untilOn(LATER);
  pressButton(LATER);
}

describe("the button", () => {
  it.each(["", "delete", "DELET", "DELETED", "LÖSCHEN", "DELETE DELETE"])(
    "does nothing with a wrong word: %j",
    async (word) => {
      await openLaterForm();
      typeWord("DELETE");
      await untilOn(LATER);
      typeWord(word);
      expect(button(LATER).getAttribute("aria-disabled")).toBe("true");
      pressButton(LATER);
      await settle();
      expect(asked()).toEqual([]);
    },
  );

  it("does nothing in the first moment, also with the right word", async () => {
    await openLaterForm();
    typeWord("DELETE");
    pressButton(LATER);
    await settle();
    expect(asked()).toEqual([]);
  });

  it("takes the German word, also with two characters for one letter", async () => {
    account("LOCKED");
    keepNewLogin("ASKED");
    await openAccount("de");
    await screen.findByRole("textbox");
    typeWord("LÖSCHEN".normalize("NFD"));
    await untilOn("Mein Konto in 7 Tagen löschen");
  });

  it("sends one request after a double press", async () => {
    await openLaterForm();
    const answer = Promise.withResolvers<object>();
    fake.answers[ASK] = answer.promise;
    typeWord("DELETE");
    await untilOn(LATER);
    const pressed = button(LATER);
    // In one step: the page has not drawn the first press yet.
    act(() => {
      pressed.click();
      pressed.click();
    });
    pressButton(LATER);
    await settle();
    expect(asked()).toEqual([ASK]);
    expect(document.body.textContent).toContain("Your request is on its way.");
    expect(button("Keep my account").getAttribute("aria-disabled")).toBe(
      "true",
    );
    account("CLOSING", PLANNED);
    answer.resolve(PLANNED);
    await screen.findByText("Your account is deleted on 08.01.1970.");
    expect(asked()).toEqual([ASK]);
  });

  it("sends nothing when another person has logged in, in another tab", async () => {
    account("LOCKED", ACTIVE, { loginMark: "TEST-a" });
    keepNewLogin("ASKED");
    await openAccount();
    await screen.findByRole("textbox");
    typeWord("DELETE");
    await untilOn(LATER);
    account("LOCKED", ACTIVE, { loginMark: "TEST-b" });
    pressButton(LATER);
    await screen.findByText("Another login is active in this browser now.");
    expect(asked()).toEqual([]);
    expect(screen.queryByRole("textbox")).toBeNull();
  });

  it("keeps the account when the person wants it", async () => {
    await openForm();
    typeWord("DELETE");
    pressButton("Keep my account");
    await screen.findByRole("button", { name: "Go on to delete" });
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(asked()).toEqual([]);
  });
});

describe("with a key", () => {
  it("says before the press that it is at once and for good", async () => {
    await openForm();
    screen.getByText(
      "This deletes all documents and all keys, now and for good.",
    );
    expect(document.body.textContent).toContain("also not the operator");
    expect(document.body.textContent).toContain("35 days or longer");
  });

  it("leaves no data of the user in the page and its stores", async () => {
    const list = [...keys.documentList({}), "TEST"];
    fake.client.setQueryData(list, { name: "TEST-1.pdf" });
    keepReturnPath(DOCUMENT, RETURN_PATHS);
    const file = new File(["TEST"], "TEST-1.pdf");
    // The file waits only for the login of its owner.
    const login = { loginMark: "TEST-mark" };
    account("OPEN", ACTIVE, login);
    fake.answers[ASK] = () => {
      account("CLOSING", RUNNING, login);
      return RUNNING;
    };
    await openForm();
    sendFiles([{ file, mediaType: "application/pdf" }], "TEST-mark");
    typeWord("DELETE");
    await untilOn(NOW);
    pressButton(NOW);
    expect(pendingFiles()).toHaveLength(1);
    await confirmWith(VAULT_CODE);
    await vi.waitFor(() => {
      expect(openPath).toHaveBeenCalledExactlyOnceWith(LOGOUT);
    });
    const [request] = fake.sent.filter(({ name }) => name === ASK);
    expect(request?.check).toBe(CHECK);
    expect(request?.key).toMatch(UUID);
    // "soft": each of them is a fault of its own, and one must not hide another one.
    expect.soft(fake.client.getQueryData(list)).toBeUndefined();
    expect
      .soft(fake.client.getQueryCache().findAll({ queryKey: keys.open }))
      .toEqual([]);
    expect.soft(pendingFiles()).toEqual([]);
    expect.soft(takeReturnPath(RETURN_PATHS)).toBeNull();
    expect.soft(readStartReason()).toBe("ACCOUNT_DELETED");
    expect.soft(tellTabs).toHaveBeenCalledWith("logged-out");
    expect(lockedPage().isLocked).toBe(true);
    // Until the browser has loaded the logout, the page says what is true.
    await screen.findByText("The deletion runs. It cannot be stopped.");
  });

  it("sends nothing when the person does not confirm", async () => {
    await openForm();
    typeWord("DELETE");
    await untilOn(NOW);
    pressButton(NOW);
    await screen.findByRole("dialog", { name: "Confirm with your key" });
    expect(document.body.textContent).toContain("Nothing is sent yet.");
    expect(document.body.textContent).not.toContain("is on its way");
    pressButton("Cancel");
    await settle();
    expect(asked()).toEqual([]);
    expect(button(NOW).getAttribute("aria-disabled")).toBeNull();
  });
});

describe("without a key", () => {
  it("waits for 7 days, and the other tabs hear of it", async () => {
    await openLaterForm();
    fake.answers[ASK] = () => {
      account("CLOSING", PLANNED);
      return PLANNED;
    };
    await pressLater();
    await screen.findByText("Your account is deleted on 08.01.1970.");
    expect(tellTabs).toHaveBeenCalledWith("locked");
    expect(openPath).not.toHaveBeenCalled();
    expect(fake.sent[0]?.check).toBeNull();
    expect(document.activeElement?.textContent).toBe(
      "Your account is deleted on 08.01.1970.",
    );
  });

  it("names the fault when the service refuses", async () => {
    await openLaterForm();
    fake.answers[ASK] = refusal("too_many_requests", 429);
    await pressLater();
    await screen.findByText("Your account was not deleted.");
    expect(button(LATER)).toBeTruthy();
  });
});

describe("the answer is lost", () => {
  it("and the account is closing", async () => {
    await openLaterForm();
    fake.answers[ASK] = () => {
      account("CLOSING", PLANNED);
      return LOST;
    };
    await pressLater();
    await screen.findByText("Your account is deleted on 08.01.1970.");
    expect(asked()).toEqual([ASK]);
  });

  it("and the account is still there", async () => {
    await openLaterForm();
    fake.answers[ASK] = LOST;
    await pressLater();
    await screen.findByText("Your account is still there.");
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(asked()).toEqual([ASK]);
  });

  it("and nobody knows more: the page only looks again", async () => {
    await openLaterForm();
    fake.answers[ASK] = () => {
      fake.answers["GET /api/account"] = LOST;
      return LOST;
    };
    await pressLater();
    await screen.findByText("The app got no answer.");
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(screen.queryByRole("radio")).toBeNull();
    account("LOCKED", ACTIVE);
    pressButton("Look again");
    await screen.findByText("Your account is still there.");
    expect(asked()).toEqual([ASK]);
  });

  it("with a key: the page ends like after a deletion", async () => {
    await openForm();
    fake.answers[ASK] = () => {
      account("CLOSING", RUNNING);
      return LOST;
    };
    typeWord("DELETE");
    await untilOn(NOW);
    pressButton(NOW);
    await confirmWith(VAULT_CODE);
    await vi.waitFor(() => {
      expect(openPath).toHaveBeenCalledExactlyOnceWith(LOGOUT);
    });
    expect(readStartReason()).toBe("ACCOUNT_DELETED");
  });
});
