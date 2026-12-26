import { act, fireEvent, screen } from "@testing-library/react";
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

const ENTER = "Enter the code that you saved";
const TYPE = "Type the key from the paper";
const START = "POST /api/vault/checks";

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
  expect(document.activeElement).toBe(await heading(title));
  const { length } = service.calls;
  const off = screen.getByRole("button", { name: button });
  expect(off.getAttribute("aria-disabled")).toBe("true");
  fireEvent.click(off);
  expect(service.calls).toHaveLength(length);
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

  await act(() => vi.advanceTimersByTimeAsync(40_000));
  screen.getByText("Possible again in 1 minute.");
  await act(() => vi.advanceTimersByTimeAsync(52_000));
  expect(screen.queryByText("Too many tries.")).toBeNull();
  expect(screen.getByLabelText<HTMLInputElement>("Vault code").value).toBe("");
  service.answers[START] = answer;
  unlock();
  await heading(KEY_FOR);
  expect(service.lines).toEqual([]);
});

it("test of the code: no field, and a new code is still possible", async () => {
  service.answers["GET /api/vault"] = vaultWith({ ...CODE, state: "ENROLLED" });
  service.answers[PUT_KEY] = tooMany(90);
  await open();
  await heading(ENTER);
  fireEvent.input(screen.getByLabelText("Vault code"), {
    target: { value: VAULT_CODE },
  });
  press("Check the code");
  await expectWait("Check the code", ENTER);
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  press("Make a new code");
  await heading("Save the code that opens your vault");
});

it("test of the key: no fields, and a new key is still possible", async () => {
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
});

it("keeps the field when the answer names no time", async () => {
  await open();
  await heading(CONTINUE);
  service.answers[START] = tooMany();
  unlock();
  await screen.findByText(/^Too many tries\. Wait some minutes\./);
  screen.getByLabelText("Vault code");
});
