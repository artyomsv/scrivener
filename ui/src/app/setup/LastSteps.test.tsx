import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { beforeEach, expect, it } from "vitest";
import {
  CODE,
  CONTINUE,
  heading,
  KEY_FOR,
  keyMethod,
  LOST,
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

beforeEach(startService);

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
  press("Make a new key");
  await heading(KEY_FOR);
  press(SHOW);
  await shownKey();
  expect(service.calls[0]?.body).toEqual({
    kind: "RECOVERY_KEY",
    replaces: NEW_KEY,
  });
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

  user("OPEN");
  service.answers["GET /api/vault"] = {
    ...vaultWith(CODE, keyMethod("ACTIVE")),
    state: "ACTIVE",
  };
  service.answers["POST /api/vault/checks"] = "state_conflict";
  pasteKey(RECOVERY_KEY);
  press(CHECK_KEY);
  await heading(WARNING);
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
  service.answers["GET /api/me"] = LOST;
  fireEvent.click(screen.getByRole("checkbox", { name: "I understand this" }));
  press("Open my vault");
  await screen.findByText("The next page did not open.", undefined, {
    timeout: 4000,
  });
  screen.getByText("TEST path /setup");
});
