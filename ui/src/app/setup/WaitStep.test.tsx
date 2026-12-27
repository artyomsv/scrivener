import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import {
  CODE,
  CONTINUE,
  heading,
  KEY_FOR,
  keyMethod,
  open,
  openStep,
  press,
  PUT_KEY,
  RECOVERY_KEY,
  service,
  SHOW,
  shownKey,
  startService,
  unlock,
  VAULT_CODE,
  vaultWith,
} from "../../test/fakeSetup";

// P02 after too many tries: no field and no button until the time is over.

const SAVE = "Save the code that opens your vault";
const ENTER = "Enter the code that you saved";
const TYPE = "Type the key from the paper";
const START = "POST /api/vault/checks";
const RESTART = "POST /api/vault";
const AGAIN_NOW = "You can try again now.";
const HOUR = 3_600_000;
const OTHER_VAULT = "00000000-0000-4000-8000-000000000009";

beforeEach(() => {
  startService();
  vi.useFakeTimers({ shouldAdvanceTime: true });
});
afterEach(() => {
  vi.useRealTimers();
});

function tooMany(retryAfter?: number): Response {
  return new Response(JSON.stringify({ code: "too_many_requests" }), {
    status: 429,
    headers: {
      "Content-Type": "application/problem+json",
      ...(retryAfter === undefined
        ? {}
        : { "Retry-After": String(retryAfter) }),
    },
  });
}

/** The page after an answer that names 90 seconds. */
async function expectWait(button: string, title: string): Promise<void> {
  await screen.findByText("Too many tries.");
  screen.getByText("Wait 2 minutes.");
  screen.getByText("Possible again in 2 minutes.");
  const place = await heading(title);
  // React moves the focus after the words are there.
  await waitFor(() => {
    expect(document.activeElement).toBe(place);
  });
  const { length } = service.calls;
  const off = screen.getByRole("button", { name: button });
  expect(off.getAttribute("aria-disabled")).toBe("true");
  fireEvent.click(off);
  expect(service.calls).toHaveLength(length);
}

/** The time goes on, and the page sees it. */
async function pass(seconds: number): Promise<void> {
  await act(() => vi.advanceTimersByTimeAsync(seconds * 1000));
}

async function refuseTestOfCode(): Promise<void> {
  service.answers["GET /api/vault"] = vaultWith({ ...CODE, state: "ENROLLED" });
  service.answers[PUT_KEY] = tooMany(90);
  await open();
  await heading(ENTER);
  fireEvent.input(screen.getByLabelText("Vault code"), {
    target: { value: VAULT_CODE },
  });
  press("Check the code");
  await expectWait("Check the code", ENTER);
}

/** From step 2 with a new code to step 3, where a wait of the old vault would show. */
async function expectFieldForNewCode(): Promise<void> {
  service.answers[PUT_KEY] = { state: "USED" };
  await heading(SAVE);
  press("Show my vault code");
  const field =
    await screen.findByLabelText<HTMLInputElement>("New vault code");
  await waitFor(() => {
    expect(field.value).not.toBe("");
  });
  press("I have saved the code");
  await heading(ENTER);
  screen.getByLabelText("Vault code");
  screen.getByRole("button", { name: "Check the code" });
  expect(screen.queryByText(/^Possible again/)).toBeNull();
  // The wait went away with the old vault, and nobody had to wait for its end.
  expect(screen.queryByText(AGAIN_NOW)).toBeNull();
}

it("continue: counts the minutes, and then the right code opens the vault", async () => {
  await open();
  await heading(CONTINUE);
  const answer = service.answers[START] ?? "";
  service.answers[START] = tooMany(90);
  unlock();
  await expectWait("Unlock", CONTINUE);
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  screen.getByText("This code is lost");

  await pass(40);
  screen.getByText("Possible again in 1 minute.");
  act(() => {
    screen.getByRole("button", { name: "Unlock" }).focus();
  });
  await pass(52);
  expect(screen.queryByText("Too many tries.")).toBeNull();
  screen.getByText(AGAIN_NOW);
  const field = screen.getByLabelText<HTMLInputElement>("Vault code");
  expect(field.value).toBe("");
  expect(document.activeElement).toBe(field);
  service.answers[START] = answer;
  unlock();
  await heading(KEY_FOR);
  expect(service.lines).toEqual([]);
});

it("test of the code: no field, and a new vault ends the wait", async () => {
  await refuseTestOfCode();
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  service.answers[RESTART] = "internal_error";
  press("Make a new code");
  await screen.findByText("No code was made.");
  screen.getByText("Possible again in 2 minutes.");

  service.answers[RESTART] = vaultWith();
  press("Make a new code");
  await expectFieldForNewCode();
});

it("continue: a new vault for a lost code ends the wait", async () => {
  await open();
  await heading(CONTINUE);
  service.answers[PUT_KEY] = tooMany(90);
  unlock();
  await expectWait("Unlock", CONTINUE);
  fireEvent.click(screen.getByText("This code is lost"));
  press("Start again");
  await expectFieldForNewCode();
});

it.each([
  ["the same vault: the wait goes on", undefined],
  ["a new vault of another tab: no wait", OTHER_VAULT],
])("reads the vault again, and finds %s", async (_, id) => {
  await refuseTestOfCode();
  service.answers["GET /api/vault"] = {
    ...vaultWith(CODE),
    ...(id === undefined ? {} : { id }),
  };
  press("Make a new code");
  await screen.findByText("The vault has changed.");
  await heading(CONTINUE);
  const isWaiting = id === undefined;
  expect(screen.queryAllByText(/^Possible again/)).toHaveLength(
    isWaiting ? 1 : 0,
  );
  expect(screen.queryAllByLabelText("Vault code")).toHaveLength(
    isWaiting ? 0 : 1,
  );
  expect(screen.queryByText(AGAIN_NOW)).toBeNull();
});

it("leaves the focus where it is at the end of the wait", async () => {
  await refuseTestOfCode();
  await pass(92);
  screen.getByText(AGAIN_NOW);
  screen.getByLabelText("Vault code");
  expect(document.activeElement).toBe(await heading(ENTER));
});

it.each([
  ["a clock that was set back", -HOUR, 92],
  ["a device that slept", HOUR, 2],
])("ends the wait with %s", async (_, jump, seconds) => {
  await refuseTestOfCode();
  vi.setSystemTime(Date.now() + jump);
  await pass(seconds);
  expect(screen.queryByText("Possible again in 2 minutes.")).toBeNull();
  screen.getByLabelText("Vault code");
});

it("test of the key: no fields, and an end in another step is no news", async () => {
  await openStep();
  press(SHOW);
  await shownKey();
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  press("I have the key on paper");
  await heading(TYPE);
  service.answers[PUT_KEY] = tooMany(90);
  const [first] = screen.getAllByRole("textbox", { name: /roup \d of 9$/ });
  if (first === undefined) throw new Error("No field");
  fireEvent.paste(first, { clipboardData: { getData: () => RECOVERY_KEY } });
  press("Check the key");
  await expectWait("Check the key", TYPE);
  expect(screen.queryAllByRole("textbox")).toEqual([]);
  press("Make a new key");
  await heading(KEY_FOR);
  // The live region keeps what it said for 7 seconds.
  await pass(92);
  expect(screen.queryByText(AGAIN_NOW)).toBeNull();

  service.answers["GET /api/vault"] = vaultWith(CODE);
  service.answers[PUT_KEY] = { state: "USED" };
  press(SHOW);
  await shownKey();
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  press("I have the key on paper");
  await heading(TYPE);
  expect(screen.getAllByRole("textbox")).toHaveLength(9);
  expect(screen.queryByText(/Too many tries/)).toBeNull();
});

it("keeps the field when the answer names no time", async () => {
  await open();
  await heading(CONTINUE);
  service.answers[START] = tooMany();
  unlock();
  await screen.findByText(/^Too many tries\. Wait some minutes\./);
  screen.getByLabelText("Vault code");
});
