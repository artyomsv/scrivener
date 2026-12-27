import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  CODE,
  CONTINUE,
  heading,
  KEY_FOR,
  keyMethod,
  LOST,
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

// The service can have taken a code or key, and only its answer got lost. The page must not call it lost,
// and it goes on as soon as the service says what is true.

const LATER = "Stop and continue later";
const ENTER = "Enter the code that you saved";
const CHECK_CODE = "Check the code";
const TYPE = "Type the key from the paper";
const CHECK_KEY = "Check the key";
const WARNING = "If you lose all keys, the data is gone. We cannot help.";
const ORDERS = /delete|destroy|lost/i;

const SAVED = { ...CODE, state: "ENROLLED" };
const READY = {
  ...vaultWith(CODE, keyMethod("ACTIVE")),
  state: "ACTIVE",
};

beforeEach(startService);
afterEach(() => {
  vi.useRealTimers();
});

async function testCode(): Promise<void> {
  service.answers["GET /api/vault"] = vaultWith(SAVED);
  await open();
  await heading(ENTER);
  fireEvent.input(screen.getByLabelText("Vault code"), {
    target: { value: VAULT_CODE },
  });
}

async function testKey(): Promise<void> {
  await openStep();
  press(SHOW);
  await shownKey();
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  press("I have the key on paper");
  await heading(TYPE);
  const [first] = screen.getAllByRole("textbox", { name: /roup \d of 9$/ });
  if (first === undefined) throw new Error("No field");
  fireEvent.paste(first, { clipboardData: { getData: () => RECOVERY_KEY } });
}

it("asks for the code once more when another tab can have tested it", async () => {
  await testCode();
  service.answers[PUT_KEY] = "method_test_failed";
  press(CHECK_CODE);
  await screen.findByText(/The code did not open the vault\./);
  // The same wrong code again. Its answer gets lost, and in the other tab the right one passes.
  service.answers[PUT_KEY] = LOST;
  service.answers["GET /api/vault"] = vaultWith(CODE);
  fireEvent.input(screen.getByLabelText("Vault code"), {
    target: { value: VAULT_CODE },
  });
  press("Try again");
  await heading(CONTINUE);
  screen.getByText("The vault has changed.");

  service.answers[PUT_KEY] = "unlock_failed";
  unlock();
  await screen.findByText(/^This key does not open your vault\./);
  service.answers[PUT_KEY] = { state: "USED" };
  unlock();
  await heading(KEY_FOR);
  screen.getByText(
    "Only one vault code opens your vault now: the one that passed its test. Delete an older one only after you have opened the vault with the code that you keep.",
  );
});

async function expectKeep(sentence: RegExp): Promise<void> {
  press(LATER);
  const { textContent } = await screen.findByRole("dialog");
  expect(textContent).toMatch(sentence);
  expect(textContent).not.toMatch(ORDERS);
}

describe.each([
  {
    name: "step 3",
    fill: testCode,
    button: CHECK_CODE,
    keep: /Keep the code that you saved until a new code has passed its test\./,
    step: ENTER,
    taken: vaultWith(CODE),
    // The page does not know which code passed, so the person enters it once more.
    next: CONTINUE,
  },
  {
    name: "step 5",
    fill: testKey,
    button: CHECK_KEY,
    keep: /Keep the paper until a new key has passed its test\./,
    step: TYPE,
    taken: READY,
    next: WARNING,
  },
])("$name", ({ fill, button, keep, step, taken, next }) => {
  it("the dialog keeps the code or key while its test runs", async () => {
    await fill();
    service.answers[PUT_KEY] = new Promise(() => undefined);
    press(button);
    await screen.findByRole("button", { name: /^Checking the/ });
    await expectKeep(keep);
  });

  it("the dialog keeps the code or key after a lost answer", async () => {
    await fill();
    service.answers[PUT_KEY] = LOST;
    service.answers["GET /api/vault"] = LOST;
    press(button);
    await waitFor(() => {
      expect(
        screen.queryByRole("button", { name: /^Checking the/ }),
      ).toBeNull();
    });
    await heading(step);
    await expectKeep(keep);
  });

  it.each([LOST, "service_unavailable", "internal_error"])(
    "goes on when the vault has taken it: %s",
    async (fault) => {
      await fill();
      service.answers[PUT_KEY] = fault;
      service.answers["GET /api/vault"] = taken;
      press(button);
      await heading(next);
    },
  );

  it("asks the vault again until the service answers", async () => {
    await fill();
    vi.useFakeTimers({ shouldAdvanceTime: true });
    service.answers[PUT_KEY] = LOST;
    service.answers["GET /api/vault"] = LOST;
    service.calls = [];
    press(button);
    await waitFor(() => {
      expect(service.calls.at(-1)?.name).toBe(PUT_KEY);
    });
    // Three calls with 1 and 2 seconds between, then a pause of 5 seconds.
    await act(() => vi.advanceTimersByTimeAsync(4000));
    await heading(step);
    service.answers["GET /api/vault"] = taken;
    await act(() => vi.advanceTimersByTimeAsync(6000));
    await heading(next);
  });

  it("asks nothing while the logout runs, and goes on after it", async () => {
    await fill();
    vi.useFakeTimers({ shouldAdvanceTime: true });
    service.answers[PUT_KEY] = LOST;
    service.answers["GET /api/vault"] = LOST;
    press(button);
    await act(() => vi.advanceTimersByTimeAsync(4000));
    await heading(step);
    press(LATER);
    // jsdom cannot open a page.
    const stop = (event: Event) => {
      event.preventDefault();
    };
    window.addEventListener("click", stop);
    fireEvent.click(await screen.findByRole("link", { name: "Log out" }));
    window.removeEventListener("click", stop);
    await screen.findByRole("button", { name: /^Logging you out/ });
    service.answers["GET /api/vault"] = taken;
    service.calls = [];
    await act(() => vi.advanceTimersByTimeAsync(7000));
    expect(service.calls).toEqual([]);
    // The logout did not come, so the dialog asks again.
    await act(() => vi.advanceTimersByTimeAsync(3000));
    press("Stay here");
    await heading(next);
  });

  it("stays when the vault has not taken it", async () => {
    await fill();
    service.answers[PUT_KEY] = LOST;
    press(button);
    await waitFor(() => {
      expect(
        screen.queryByRole("button", { name: /^Checking the/ }),
      ).toBeNull();
    });
    // Time for the page to read the vault.
    await act(() => new Promise((resolve) => setTimeout(resolve, 50)));
    await heading(step);
  });
});
