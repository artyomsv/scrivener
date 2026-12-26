import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { beforeEach, expect, it, vi } from "vitest";
import { switchLanguage } from "../../i18n/switchLanguage";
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
import { isHeldByReact } from "../../test/heldByReact";

// Step 4 of P02: the recovery key. SetupPage.test.tsx has the steps before it, and LastSteps.test.tsx the
// ones after it.

const OLD_KEY = "00000000-0000-4000-8000-000000000004";
const OLD_PAPER = "An older paper with a recovery key does not work any more.";

beforeEach(startService);

it("opens the vault with the tested code, and makes no key before the click", async () => {
  await open();
  await heading(CONTINUE);
  screen.getByText("Your vault code is tested and stays.");
  unlock();
  const title = await heading(KEY_FOR);
  // Only now: a code has passed its test.
  screen.getByText(
    /^Only one vault code opens your vault now: the one that passed its test\./,
  );
  await waitFor(() => {
    expect(document.activeElement).toBe(title);
  });
  expect(service.calls.map(({ name }) => name)).toEqual([
    "POST /api/vault/checks",
    PUT_KEY,
  ]);
  expect(service.calls[0]?.body).toEqual({
    purpose: "UNLOCK",
    methodKind: "VAULT_CODE",
  });
  expect(screen.queryByRole("region", { name: "Recovery key" })).toBeNull();
  expect(service.lines).toEqual([]);
});

it("shows the first key after the vault took it, and React never has it", async () => {
  const container = await openStep();
  press(SHOW);
  const groups = await shownKey();
  expect(service.calls.map(({ name }) => name)).toEqual([
    "POST /api/vault/methods",
    "POST /api/vault/checks",
    PUT_KEY,
  ]);
  expect(service.calls[0]?.body).toEqual({ kind: "RECOVERY_KEY" });
  expect(service.calls[1]?.body).toEqual({
    purpose: "ENROL_METHOD",
    methodKind: "RECOVERY_KEY",
    methodId: NEW_KEY,
  });
  screen.getByText("Key no. 1, 01.01.1970");
  expect(screen.queryByText(OLD_PAPER)).toBeNull();
  for (const text of [groups.join("-"), groups.join(""), "DV1:"]) {
    expect(isHeldByReact(container, text)).toBe(false);
  }
  const pictures = screen.getAllByRole("img", { hidden: true });
  const codes = pictures.filter(
    (each) => each.getAttribute("aria-label") === "QR code of the recovery key",
  );
  expect(codes).toHaveLength(2);
  for (const code of codes) {
    // 29 squares and 4 empty ones on each side.
    expect(code.getAttribute("viewBox")).toBe("-4 -4 37 37");
    expect(code.firstElementChild?.getAttribute("d")).toMatch(/^M0 0h1v1h-1z/);
  }
  expect(screen.queryByRole("button", { name: /copy|download/i })).toBeNull();
  expect(document.title).toBe("Recovery key");
  expect(service.lines).toEqual([]);

  const print = vi.fn();
  vi.stubGlobal("print", print);
  press("Print");
  expect(print).toHaveBeenCalledTimes(1);

  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  press("I have the key on paper");
  await heading("Type the key from the paper");
  expect(document.title).not.toBe("Recovery key");
  expect(container.textContent).not.toContain(groups[0]);
});

// No paper of an untested key exists, so the service gives its number again.
it.each<[string, object, string, boolean]>([
  ["UNTESTED", { keyNumber: 1 }, "Key no. 1, 01.01.1970", false],
  ["UNTESTED", {}, "Key no. 1, 01.01.1970", false],
  ["ENROLLED", { keyNumber: 2 }, "Key no. 2, 01.01.1970", true],
  ["ENROLLED", { contentDamaged: true }, "01.01.1970", true],
])(
  "replaces an older key, and shows the number of the service: %s %j",
  async (state, answer, facts, hasOldPaper) => {
    service.answers["GET /api/vault"] = vaultWith(
      CODE,
      keyMethod(state, OLD_KEY),
    );
    madeKey(answer);
    await openStep();
    press(SHOW);
    if (state === "ENROLLED") await confirmWith(VAULT_CODE);
    await shownKey();
    screen.getByText(facts);
    expect(screen.queryByText(OLD_PAPER) !== null).toBe(hasOldPaper);
    const [made] = service.calls.filter(
      ({ name }) => name === "POST /api/vault/methods",
    );
    expect(made?.body).toEqual({ kind: "RECOVERY_KEY", replaces: OLD_KEY });
    expect(made?.checkId).toBe(state === "ENROLLED" ? CHECK : undefined);
  },
);

it.each(["internal_error", "check_expired", LOST])(
  "shows no key that the vault did not take, and tries again: %s",
  async (fault) => {
    await openStep();
    service.answers[PUT_KEY] = fault;
    press(SHOW);
    await screen.findByText("No key was made.");
    expect(screen.queryByRole("region", { name: "Recovery key" })).toBeNull();
    expect(screen.queryByText(OLD_PAPER)).toBeNull();
    service.answers[PUT_KEY] = { state: "USED" };
    // The service has the method of the first try. No paper has its key.
    service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("UNTESTED"));
    press(SHOW);
    await shownKey();
    screen.getByText("Key no. 1, 01.01.1970");
    expect(screen.queryByText(OLD_PAPER)).toBeNull();
  },
);

it("makes the next key after the page was left", async () => {
  await openStep();
  press(SHOW);
  await shownKey();
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  madeKey({ keyNumber: 2 });
  await heading(CONTINUE);
  unlock();
  await heading(KEY_FOR);
  press(SHOW);
  await confirmWith(VAULT_CODE);
  await shownKey();
  screen.getByText("Key no. 2, 01.01.1970");
  screen.getByText(OLD_PAPER);
  // The new key is not tested yet.
  screen.getByText("Do not mix it up with the new one.");
  expect(screen.queryByText(/destroy/i)).toBeNull();
});

it("keeps the saved key when the person does not confirm", async () => {
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  await openStep();
  // A click of the test does not give the focus.
  screen.getByRole("button", { name: SHOW }).focus();
  press(SHOW);
  await screen.findByRole("dialog", { name: "Confirm with your key" });
  screen.getByText(/^You want to make a new recovery key\./);
  // No recovery key is tested yet.
  expect(screen.queryByRole("button", { name: /recovery key/ })).toBeNull();
  press("Cancel");
  await waitFor(() => {
    expect(document.activeElement?.textContent).toBe(SHOW);
  });
  expect(service.calls).toEqual([]);
  expect(screen.queryByText("No key was made.")).toBeNull();
});

it("goes back to the code when the vault closed before the confirmation", async () => {
  service.answers["GET /api/vault"] = vaultWith(CODE, keyMethod("ENROLLED"));
  await openStep();
  service.answers["POST /api/vault/checks"] = "vault_locked";
  press(SHOW);
  await confirmWith(VAULT_CODE);
  await screen.findByText("Your session ended for safety.");
  expect(screen.queryByRole("dialog")).toBeNull();
});

it("keeps the key on its sheet when the language changes", async () => {
  await openStep();
  press(SHOW);
  const before = (await shownKey()).join("-");
  await act(() => switchLanguage("de"));
  const sheet = await screen.findByRole("region", {
    name: "Wiederherstellungsschlüssel",
  });
  const text = sheet.textContent.replaceAll(/[\s-]/g, "");
  // Not "toContain": a red test would print the key.
  const [groups, check] = [before.slice(0, -5), before.slice(-4)];
  expect(text.includes(groups.replaceAll("-", ""))).toBe(true);
  expect(text.includes(`Prüfgruppe:${check}`)).toBe(true);
  expect(document.title).toBe("Wiederherstellungsschlüssel");
});

it("refuses the recovery key from the paper, and sends nothing", async () => {
  await open();
  await heading(CONTINUE);
  unlock(RECOVERY_KEY);
  await screen.findByText("This is your recovery key, not your vault code.");
  expect(service.calls).toEqual([]);
  unlock();
  await heading(KEY_FOR);
});

it("asks for the code again when the vault is closed", async () => {
  await openStep();
  service.answers["POST /api/vault/methods"] = "vault_locked";
  press(SHOW);
  await heading(CONTINUE);
  screen.getByText("Your session ended for safety.");
});

it("reads the vault again when another tab has started again", async () => {
  await openStep();
  service.answers["GET /api/vault"] = vaultWith();
  press(SHOW);
  await heading("Save the code that opens your vault");
  expect(service.calls).toEqual([]);
});

it("forgets the key when the page is left, so Back does not show it", async () => {
  await openStep();
  press(SHOW);
  await shownKey();
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  expect(screen.queryByRole("region", { name: "Recovery key" })).toBeNull();
  await heading(CONTINUE);
});

it("names a refused code, and starts again without it", async () => {
  await open();
  await heading(CONTINUE);
  service.answers[PUT_KEY] = "unlock_failed";
  unlock();
  await screen.findByText(
    "This key does not open your vault. Is it an older code? Enter the newest one.",
  );
  fireEvent.click(screen.getByText("This code is lost"));
  press("Start again");
  await heading("Save the code that opens your vault");
  expect(service.calls.at(-1)?.body).toEqual({ restart: true });
});

it("makes no key when another tab has ended the set-up", async () => {
  await openStep();
  service.answers["GET /api/vault"] = { ...vaultWith(CODE), state: "ACTIVE" };
  press("Show my recovery key");
  await waitFor(() => {
    expect(screen.queryByRole("heading", { name: KEY_FOR })).toBeNull();
  });
  expect(service.calls).toEqual([]);
});

it("has all texts in German", async () => {
  const container = await open("de");
  const keys = /(setup|stepper|vault_code|recovery_key|unlock)\.[a-z]/;
  await heading("Richten Sie Ihren Tresor weiter ein");
  expect(container.textContent).not.toMatch(keys);
  fireEvent.input(screen.getByLabelText("Tresorcode"), {
    target: { value: VAULT_CODE },
  });
  fireEvent.submit(screen.getByLabelText("Tresorcode"));
  await heading(
    "Ihr Wiederherstellungsschlüssel öffnet den Tresor, wenn der Code verloren ist",
  );
  press("Meinen Wiederherstellungsschlüssel anzeigen");
  await screen.findByText("Schlüssel Nr. 1, 01.01.1970");
  expect(container.textContent).not.toMatch(keys);
});
