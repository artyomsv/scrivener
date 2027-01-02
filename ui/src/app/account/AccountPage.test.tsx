import { act, cleanup, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LANGUAGES } from "../../i18n/language";
import { endPageLock } from "../../session/lockedPage";
import {
  dropDeletionEnd,
  dropReturnPath,
  dropStartReason,
  keepNewLogin,
  readNewLogin,
  takeReturnPath,
} from "../../session/returnPath";
import { tellTabs } from "../../session/tabMessages";
import {
  account,
  ACTIVE,
  ASK,
  asked,
  button,
  CANCEL,
  fake,
  flags,
  LOST,
  openAccount,
  PATH,
  PLANNED,
  pressButton,
  refusal,
  RUNNING,
  settle,
  startAccount,
  typeWord,
  untilOn,
} from "../../test/fakeAccount";
import { openPath } from "../browserPage";
import { RETURN_PATHS } from "../pages";

vi.mock("../browserPage", { spy: true });
vi.mock("../../session/tabMessages", { spy: true });

const DELETE = "Delete my account";
const LATER = "Delete my account in 7 days";
const STOP = "Cancel the deletion";
const AGAIN = "Log in again";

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

function pageText(): string {
  return document.body.textContent;
}

/** The names of all buttons beside those of the frame. */
function buttons(): string[] {
  return screen
    .queryAllByRole("button")
    .map(({ textContent }) => textContent)
    .filter((name) => name !== "");
}

describe("before the deletion", () => {
  it.each([
    [
      "en",
      "Delete my account",
      "All keys, also the recovery key",
      "The access log for 12 months, without your name",
      "The account is deleted at once.",
      "The account is deleted after 7 days",
    ],
    [
      "de",
      "Mein Konto löschen",
      "Alle Schlüssel, auch der Wiederherstellungsschlüssel",
      "Das Zugriffsprotokoll für 12 Monate, ohne Ihren Namen",
      "Das Konto wird sofort gelöscht.",
      "Das Konto wird nach 7 Tagen gelöscht",
    ],
  ] as const)(
    "says in %s what goes, what stays and both ways",
    async (language, title, ...sentences) => {
      await openAccount(language);
      await screen.findByRole("heading", { level: 3, name: title });
      for (const sentence of sentences) expect(pageText()).toContain(sentence);
    },
  );

  it("offers the export with its flag, and says that it does not have everything", async () => {
    flags("account-deletion", "export");
    await openAccount();
    const link = await screen.findByRole("link", { name: "Export first" });
    expect(link.getAttribute("href")).toBe("/settings/export");
    expect(pageText()).toContain("The export does not have everything yet.");
    expect(pageText()).not.toContain("cannot export everything at once");
  });

  it("offers no export without its flag", async () => {
    await openAccount();
    await screen.findByText("Take your documents with you first.");
    expect(pageText()).toContain("The app cannot export everything at once");
    expect(screen.queryByRole("link", { name: "Export first" })).toBeNull();
  });

  it("offers nothing that deletes while the flag is off", async () => {
    flags();
    await openAccount();
    await screen.findByText("The app cannot delete an account yet.");
    expect(buttons()).toEqual([]);
    expect(screen.queryByRole("radio")).toBeNull();
    expect(pageText()).not.toContain("This is deleted");
  });

  it.each(["NO_VAULT", "SETUP"])(
    "has only the way with the new login: %s",
    async (appState) => {
      account(appState);
      await openAccount();
      await screen.findByText(/^You have no finished vault yet/);
      expect(screen.queryByRole("radio")).toBeNull();
      expect(buttons()).toEqual([AGAIN]);
    },
  );

  it("says to a person without a key that only a key opens the documents", async () => {
    await openAccount();
    await screen.findByText(/you can download each original/);
    act(() => {
      screen.getByRole("radio", { name: /^No, I lost all keys/ }).click();
    });
    expect(pageText()).toContain(
      "Without a key nobody can open your documents.",
    );
    expect(pageText()).not.toContain("you can download each original");
  });

  it("unlocks a locked vault first, and comes back here", async () => {
    account("LOCKED");
    const router = await openAccount();
    await screen.findByText(/^Your vault is locked\./);
    expect(
      screen.queryByRole("button", { name: "Go on to delete" }),
    ).toBeNull();
    pressButton("Unlock");
    expect(router.state.location.pathname).toBe("/unlock");
    expect(takeReturnPath(RETURN_PATHS)).toBe(PATH);
  });

  it("says that the account cannot be shown, and tries again", async () => {
    fake.answers["GET /api/account"] = refusal("internal_error", 500);
    await openAccount();
    await screen.findByText("The account cannot be shown.");
    account("OPEN");
    pressButton("Try again");
    await screen.findByRole("heading", { level: 3, name: DELETE });
  });
});

describe("the new login", () => {
  it("keeps only the fixed path of this page for the way back", async () => {
    window.history.replaceState(
      null,
      "",
      "/settings/account?return=https://canary.invalid/#//canary.invalid",
    );
    account("LOCKED");
    await openAccount();
    await screen.findAllByRole("radio");
    act(() => {
      screen.getByRole("radio", { name: /^No, I lost all keys/ }).click();
    });
    pressButton(AGAIN);
    window.history.replaceState(null, "", "/");
    expect(openPath).toHaveBeenCalledExactlyOnceWith(
      "/api/auth/login?prompt=login&ui_locales=en",
    );
    expect(takeReturnPath(["/settings/account"])).toBe(PATH);
    expect(readNewLogin()).toBe("ASKED");
    expect(asked()).toEqual([]);
  });

  it.each(LANGUAGES)("comes back to the word to type: %s", async (language) => {
    account("LOCKED");
    keepNewLogin("ASKED");
    await openAccount(language);
    const word = language === "en" ? "DELETE" : "LÖSCHEN";
    await screen.findByRole("textbox", { name: new RegExp(word) });
    expect(pageText()).toContain(language === "en" ? "in 7 days" : "7 Tagen");
    expect(pageText()).toContain(
      language === "en" ? "also not the operator" : "auch der Betreiber nicht",
    );
    expect(readNewLogin()).toBeNull();
  });

  it("says that the login service is away", async () => {
    account("LOCKED");
    keepNewLogin("AWAY");
    await openAccount();
    await screen.findByText("The login service does not answer now.");
    expect(pageText()).toContain("nothing was deleted");
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(buttons()).toContain(AGAIN);
    // This person has no key, so "Unlock" would be no help.
    expect(buttons()).not.toContain("Unlock");
    expect(
      screen.getByRole<HTMLInputElement>("radio", { name: /^No, I lost/ })
        .checked,
    ).toBe(true);
  });

  it("names the account of the login before the last press", async () => {
    account("LOCKED", ACTIVE, { email: "TEST-a@example.invalid" });
    keepNewLogin("ASKED");
    await openAccount();
    await screen.findByText("This is the account of TEST-a@example.invalid.");
  });

  it("is asked for again when the service finds the login too old", async () => {
    account("LOCKED");
    keepNewLogin("ASKED");
    fake.answers[ASK] = refusal("fresh_login_required", 403);
    await openAccount();
    await screen.findByRole("textbox");
    typeWord("DELETE");
    await untilOn(LATER);
    pressButton(LATER);
    await screen.findByText("Log in again to confirm that it is you.");
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(
      screen.getByRole<HTMLInputElement>("radio", { name: /^No, I lost/ })
        .checked,
    ).toBe(true);
    expect(document.activeElement?.textContent).toBe("Account");
  });
});

describe("the account is closing", () => {
  it("shows the day, and brings the account back", async () => {
    account("CLOSING", PLANNED);
    fake.answers[CANCEL] = () => {
      account("LOCKED");
      return ACTIVE;
    };
    await openAccount();
    const title = "Your account is deleted on 08.01.1970.";
    await screen.findByRole("heading", { level: 2, name: title });
    expect(pageText()).toContain("the planned deletion is taken back");
    await untilOn(STOP);
    pressButton(STOP);
    await screen.findByText("The deletion is cancelled. Your account stays.");
    await screen.findByRole("heading", { level: 3, name: DELETE });
    expect(asked()).toEqual([CANCEL]);
    expect(tellTabs).toHaveBeenCalledWith("locked");
    expect(document.activeElement?.textContent).toBe("Account");
  });

  it("can be cancelled while the flag is off", async () => {
    flags();
    account("CLOSING", PLANNED);
    fake.answers[CANCEL] = () => {
      account("NO_VAULT");
      return ACTIVE;
    };
    await openAccount();
    await screen.findByRole("button", { name: STOP });
    await untilOn(STOP);
    pressButton(STOP);
    await screen.findByText("The app cannot delete an account yet.");
    expect(pageText()).toContain("The deletion is cancelled.");
  });

  it("has no button to cancel while the deletion runs", async () => {
    account("CLOSING", RUNNING);
    await openAccount();
    await screen.findByText("The deletion runs. It cannot be stopped.");
    expect(buttons()).toEqual([]);
  });

  it("shows that the deletion runs when it started before the cancel", async () => {
    account("CLOSING", PLANNED);
    fake.answers[CANCEL] = () => {
      account("CLOSING", RUNNING);
      return refusal("state_conflict", 409);
    };
    await openAccount();
    await screen.findByRole("button", { name: STOP });
    await untilOn(STOP);
    pressButton(STOP);
    await screen.findByText("The deletion started before you cancelled it.");
    screen.getByText("The deletion runs. It cannot be stopped.");
    expect(buttons()).toEqual([]);
  });

  it("says that it is still planned when the cancel did not work", async () => {
    account("CLOSING", PLANNED);
    fake.answers[CANCEL] = LOST;
    await openAccount();
    await screen.findByRole("button", { name: STOP });
    await untilOn(STOP);
    pressButton(STOP);
    await screen.findByText("The deletion is still planned.");
    await settle();
    expect(button(STOP).getAttribute("aria-disabled")).toBeNull();
  });

  it("cancels nothing when another person has logged in, in another tab", async () => {
    account("CLOSING", PLANNED, { loginMark: "TEST-a" });
    await openAccount();
    await screen.findByRole("button", { name: STOP });
    await untilOn(STOP);
    account("CLOSING", PLANNED, { loginMark: "TEST-b" });
    pressButton(STOP);
    await screen.findByText("Another login is active in this browser now.");
    expect(asked()).toEqual([]);
  });

  it("follows another device that has cancelled", async () => {
    account("CLOSING", PLANNED);
    await openAccount();
    await screen.findByRole("button", { name: STOP });
    account("LOCKED");
    await act(() => fake.client.invalidateQueries());
    await screen.findByRole("heading", { level: 3, name: DELETE });
    expect(asked()).toEqual([]);
  });
});
