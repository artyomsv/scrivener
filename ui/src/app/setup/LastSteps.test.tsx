import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import {
  CHECK,
  CODE,
  confirmWith,
  CONTINUE,
  heading,
  KEY_FOR,
  keyMethod,
  LOST,
  madeKey,
  NEW_KEY,
  openStep,
  press,
  PUT_KEY,
  RECOVERY_KEY,
  service,
  SHOW,
  shownKey,
  startService,
  unlock,
  user,
  VAULT_CODE,
  vaultWith,
} from "../../test/fakeSetup";

// Steps 5 and 6 of P02: the test of the recovery key, and the warning.

const OTHER_KEY = "00000000-0000-4000-8000-000000000006";
const TYPE = "Type the key from the paper";
const WARNING = "If you lose all keys, the data is gone. We cannot help.";
const DONE = "I have the key on paper";
const CHECK_KEY = "Check the key";
const KEEP_BOTH =
  "Keep a paper without a number until you have opened your vault with one of your papers. If two papers look the same, keep both until one has opened your vault.";

beforeEach(startService);
afterEach(() => {
  vi.useRealTimers();
});

/** The app asks 3 times for an answer that does not come, with 1 and 2 seconds between. */
async function endRetries(): Promise<void> {
  await act(() => vi.advanceTimersByTimeAsync(4000));
}

/** The vault after the test of a key. */
function readyVault(key: object): object {
  return { ...vaultWith(CODE, key), state: "ACTIVE" };
}

function fields(): HTMLInputElement[] {
  return screen.getAllByRole("textbox", { name: /roup \d of 9$/ });
}

/** Pastes the key into the first field. */
function pasteKey(key: string): void {
  const [first] = fields();
  if (first === undefined) throw new Error("No field");
  fireEvent.paste(first, { clipboardData: { getData: () => key } });
}

async function openCheck(): Promise<void> {
  await openStep();
  press(SHOW);
  await shownKey();
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  press(DONE);
  const title = await heading(TYPE);
  await waitFor(() => {
    expect(document.activeElement).toBe(title);
  });
  service.calls = [];
}

async function openWarning(): Promise<void> {
  await openCheck();
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await heading(WARNING);
}

it("begins with empty fields, and tests the key of the paper", async () => {
  await openCheck();
  expect(fields().map(({ value }) => value)).toEqual(Array(9).fill(""));
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  const title = await heading(WARNING);
  await waitFor(() => {
    expect(document.activeElement).toBe(title);
  });
  expect(service.calls).toEqual([
    {
      name: "POST /api/vault/checks",
      body: {
        purpose: "TEST_METHOD",
        methodKind: "RECOVERY_KEY",
        methodId: NEW_KEY,
      },
    },
    { name: PUT_KEY, body: null },
  ]);
  expect(service.lines).toEqual([]);
});

it.each([
  [VAULT_CODE, "This is your vault code, not your recovery key."],
  [RECOVERY_KEY.replace("0M30", "0M3U"), "Group 3 has a wrong character."],
])("sends nothing after a mistake: %s", async (key, sentence) => {
  await openCheck();
  pasteKey(key);
  press(CHECK_KEY);
  await screen.findByText(sentence);
  expect(service.calls).toEqual([]);
});

it("says that another key was typed, and takes the right one after it", async () => {
  await openCheck();
  service.answers[PUT_KEY] = "method_test_failed";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await screen.findByText("The key did not open the vault.");
  await waitFor(() => {
    expect(document.activeElement).toBe(fields()[0]);
  });
  expect(fields().map(({ value }) => value)).toEqual(Array(9).fill(""));

  service.answers[PUT_KEY] = { state: "USED" };
  pasteKey(RECOVERY_KEY);
  press("Try again");
  await heading(WARNING);
});

it("goes back to step 4 for a new key, which replaces this one", async () => {
  await openCheck();
  madeKey({ keyNumber: 2 });
  press("Make a new key");
  await heading(KEY_FOR);
  press(SHOW);
  await confirmWith(VAULT_CODE);
  await shownKey();
  expect(service.calls.slice(0, 3)).toEqual([
    {
      name: "POST /api/vault/checks",
      body: { purpose: "REPLACE_RECOVERY_KEY", methodKind: "VAULT_CODE" },
    },
    { name: PUT_KEY, body: null },
    {
      name: "POST /api/vault/methods",
      body: { kind: "RECOVERY_KEY", replaces: NEW_KEY },
      checkId: CHECK,
    },
  ]);
  screen.getByText("Key no. 2, 01.01.1970");
});

it("asks for the vault code when the session has ended", async () => {
  await openCheck();
  service.answers["POST /api/vault/checks"] = "vault_locked";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await heading(CONTINUE);
  screen.getByText("Your session ended for safety.");
});

it("does not ask for the paper of a key that another tab has replaced", async () => {
  await openStep();
  press(SHOW);
  await shownKey();
  const newer = vaultWith(CODE, keyMethod("ENROLLED", OTHER_KEY));
  service.answers["GET /api/vault"] = newer;
  press(DONE);
  await heading(CONTINUE);
  screen.getByText("The vault has changed.");
  expect(screen.queryByRole("region", { name: "Recovery key" })).toBeNull();
});

it("says that the vault has changed when another tab replaces the key later", async () => {
  await openCheck();
  const newer = vaultWith(CODE, keyMethod("ENROLLED", OTHER_KEY));
  service.answers["GET /api/vault"] = newer;
  service.answers["POST /api/vault/checks"] = "not_found";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await heading(CONTINUE);
  screen.getByText("The vault has changed.");
  unlock();
});

it("goes on when only the answer of the test got lost", async () => {
  await openCheck();
  service.answers[PUT_KEY] = LOST;
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await waitFor(() => {
    expect(fields()[0]?.getAttribute("aria-describedby")).toContain(" ");
  });

  vi.useFakeTimers({ shouldAdvanceTime: true });
  user("OPEN");
  service.answers["GET /api/vault"] = LOST;
  service.answers["POST /api/vault/checks"] = "state_conflict";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  // The page still looks, so it does not say that the key failed.
  await waitFor(() => {
    expect(service.calls).toHaveLength(3);
  });
  await act(() => vi.advanceTimersByTimeAsync(500));
  expect(screen.queryByText(/^This is not possible any more\./)).toBeNull();
  screen.getByRole("button", { name: /^Checking the key/ });
  expect(fields().every(({ disabled }) => disabled)).toBe(true);

  service.answers["GET /api/vault"] = readyVault(keyMethod("ACTIVE"));
  await endRetries();
  await heading(WARNING);
});

it("shows no warning when another key is the tested one", async () => {
  await openCheck();
  user("OPEN");
  const other = readyVault(keyMethod("ACTIVE", OTHER_KEY));
  service.answers["GET /api/vault"] = other;
  service.answers["POST /api/vault/checks"] = "not_found";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await screen.findByText("TEST path /");
  expect(screen.queryByRole("heading", { name: WARNING })).toBeNull();
});

it("shows no warning while the vault is not ready", async () => {
  await openCheck();
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ACTIVE"));
  service.answers["POST /api/vault/checks"] = "state_conflict";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await heading(CONTINUE);
  screen.getByText("The vault has changed.");
});

it("asks for the key again when the time was over", async () => {
  await openCheck();
  service.answers[PUT_KEY] = "check_expired";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await screen.findByText("The time was over. Check the key again.");
  await heading(TYPE);
});

it.each(["contentDamaged", "oldKeyMissing"])(
  "names no number on the warning with %s",
  async (reason) => {
    madeKey({ [reason]: true });
    await openWarning();
    screen.getByText("Recovery key on paper, tested.");
    // An older paper can have the same day, so nobody may destroy one now.
    screen.getByText("Keep the paper “01.01.1970”.");
    screen.getByText(
      `An older paper can have the same day, but it opens nothing. ${KEEP_BOTH}`,
    );
    expect(screen.queryByText(/destroy/i)).toBeNull();
  },
);

it("names the right paper after its test, and only then ends the older ones", async () => {
  madeKey({ keyNumber: 2 });
  await openStep();
  expect(screen.queryByText(/destroy/i)).toBeNull();
  press(SHOW);
  await shownKey();
  screen.getByText("Do not mix it up with the new one.");
  expect(screen.queryByText(/destroy/i)).toBeNull();
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  press(DONE);
  await heading(TYPE);
  expect(screen.queryByText(/destroy/i)).toBeNull();
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await heading(WARNING);
  screen.getByText("Keep the paper “Key no. 2, 01.01.1970”.");
  // The right paper can have no number, when the person wrote it by hand.
  screen.getByText(
    `Only this recovery key opens your vault now. Destroy an older paper if its number is lower. ${KEEP_BOTH}`,
  );
});

it("forgets the typed groups when the page is left", async () => {
  await openCheck();
  pasteKey(RECOVERY_KEY);
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  expect(screen.queryAllByRole("textbox", { name: /roup \d of 9$/ })).toEqual(
    [],
  );
  await heading(CONTINUE);
});

it("opens the home page only after the person has understood the warning", async () => {
  await openWarning();
  screen.getByText("Recovery key no. 1 on paper, tested.");
  // It is the first key of this vault, so no notice is there.
  expect(screen.queryByText(/^Keep the paper/)).toBeNull();
  user("OPEN");
  const place = screen.getByLabelText("Where do you keep the paper?");
  fireEvent.change(place, { target: { value: "TEST place" } });
  press("Open my vault");
  screen.getByText("Tick “I understand this” first.");
  screen.getByText("TEST path /setup");

  fireEvent.click(screen.getByRole("checkbox", { name: "I understand this" }));
  service.calls = [];
  press("Open my vault");
  await screen.findByText("TEST path /");
  // Nothing sends the place of the paper.
  expect(service.calls).toEqual([]);
});

it("stays on the warning when the next page cannot open", async () => {
  await openWarning();
  vi.useFakeTimers({ shouldAdvanceTime: true });
  service.answers["GET /api/me"] = LOST;
  fireEvent.click(screen.getByRole("checkbox", { name: "I understand this" }));
  press("Open my vault");
  await endRetries();
  await screen.findByText("The next page did not open.");
  screen.getByText("TEST path /setup");
});
