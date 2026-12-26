import { QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { StrictMode } from "react";
import { MemoryRouter } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../../api/queryClient";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import { switchLanguage } from "../../i18n/switchLanguage";
import { isHeldByReact } from "../../test/heldByReact";
import { renderWithText } from "../../test/renderWithText";
import { watchConsole } from "../../test/watchConsole";
import { SetupPage } from "./SetupPage";

// Step 4 of P02: the recovery key. SetupPage.test.tsx has the steps before it.

const VAULT = "00000000-0000-4000-8000-000000000003";
const CODE_METHOD = "00000000-0000-4000-8000-000000000002";
const OLD_KEY = "00000000-0000-4000-8000-000000000004";
const NEW_KEY = "00000000-0000-4000-8000-000000000005";
const CHECK = "00000000-0000-4000-8000-000000000001";
const PUT_KEY = `PUT /api/vault/checks/${CHECK}/unlock-key`;
const CONTINUE = "Continue with your set-up";
const KEY_FOR = "Your recovery key opens the vault if the code is lost";
const SHOW = "Show my recovery key";
/** V10 of part 01, section 21.2. The secret counts from 0, so nobody can use it. */
const VAULT_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";
const RECOVERY_KEY = VAULT_CODE.replace("FVAM", "PKBN");
const LOST = "TEST no answer";
const OLD_PAPER = "An older paper with a recovery key does not work any more.";
const GROUP = /^[0-9A-HJKMNP-TV-Z]{4}$/;

const CODE = { id: CODE_METHOD, kind: "VAULT_CODE", state: "ACTIVE" };

interface Call {
  /** Method and path. */
  name: string;
  body: unknown;
}

let calls: Call[];
/** What each call answers: a code of an error, or the JSON. */
let answers: Record<string, string | object>;
let lines: unknown[][];

function vaultWith(...methods: object[]): object {
  return { id: VAULT, state: "SETUP", version: 1, methods };
}

function answerOf(name: string): Response {
  const answer = answers[name];
  if (typeof answer === "object") return Response.json(answer);
  return new Response(JSON.stringify({ code: answer ?? "internal_error" }), {
    status: 409,
    headers: { "Content-Type": "application/problem+json" },
  });
}

beforeEach(() => {
  calls = [];
  lines = watchConsole();
  answers = {
    "GET /api/me": { appState: "SETUP", roles: [], version: "TEST-0.0.1" },
    "GET /api/vault": vaultWith(CODE),
    "POST /api/vault": vaultWith(),
    "POST /api/vault/methods": {
      id: NEW_KEY,
      createdAt: "1970-01-01T12:00:00Z",
    },
    "POST /api/vault/checks": { id: CHECK, vaultId: VAULT },
    [PUT_KEY]: { state: "USED" },
  };
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const name = `${init.method ?? "GET"} ${path}`;
    if (init.method !== "GET") {
      const { body } = init;
      calls.push({
        name,
        body: typeof body === "string" ? JSON.parse(body) : null,
      });
    }
    return answers[name] === LOST
      ? Promise.reject(new TypeError("TEST"))
      : Promise.resolve(answerOf(name));
  });
});

async function open(language: Language = "en"): Promise<HTMLElement> {
  const client = makeQueryClient();
  client.setQueryData(["login", "me"], answers["GET /api/me"]);
  const { container } = await renderWithText(
    <StrictMode>
      <QueryClientProvider client={client}>
        <LiveRegions>
          <MemoryRouter>
            <SetupPage appName="TEST app" />
          </MemoryRouter>
        </LiveRegions>
      </QueryClientProvider>
    </StrictMode>,
    language,
  );
  return container;
}

function press(name: string): void {
  fireEvent.click(screen.getByRole("button", { name }));
}

function heading(name: string): Promise<HTMLElement> {
  return screen.findByRole("heading", { level: 2, name });
}

function unlock(code = VAULT_CODE): void {
  fireEvent.input(screen.getByLabelText("Vault code"), {
    target: { value: code },
  });
  press("Unlock");
}

/** Goes on with a tested code to the button for the key. */
async function openStep(): Promise<HTMLElement> {
  const container = await open();
  await heading(CONTINUE);
  unlock();
  await heading(KEY_FOR);
  calls = [];
  return container;
}

/** The 9 groups on the sheet. */
async function shownKey(): Promise<string[]> {
  const sheet = await screen.findByRole("region", { name: "Recovery key" });
  const groups = [...sheet.querySelectorAll("[translate=no]")].flatMap(
    (place) =>
      place.children.length > 0
        ? [...place.children].map(({ textContent }) => textContent)
        : [place.textContent],
  );
  expect(groups.filter((group) => GROUP.test(group))).toHaveLength(9);
  return groups;
}

it("opens the vault with the tested code, and makes no key before the click", async () => {
  await open();
  await heading(CONTINUE);
  screen.getByText("Your vault code is tested and stays.");
  unlock();
  const title = await heading(KEY_FOR);
  await waitFor(() => {
    expect(document.activeElement).toBe(title);
  });
  expect(calls.map(({ name }) => name)).toEqual([
    "POST /api/vault/checks",
    PUT_KEY,
  ]);
  expect(calls[0]?.body).toEqual({
    purpose: "UNLOCK",
    methodKind: "VAULT_CODE",
  });
  expect(screen.queryByRole("region", { name: "Recovery key" })).toBeNull();
  expect(lines).toEqual([]);
});

it("shows the first key after the vault took it, and React never has it", async () => {
  const container = await openStep();
  press(SHOW);
  const groups = await shownKey();
  expect(calls.map(({ name }) => name)).toEqual([
    "POST /api/vault/methods",
    "POST /api/vault/checks",
    PUT_KEY,
  ]);
  expect(calls[0]?.body).toEqual({ kind: "RECOVERY_KEY" });
  expect(calls[1]?.body).toEqual({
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
  expect(lines).toEqual([]);

  const print = vi.fn();
  vi.stubGlobal("print", print);
  press("Print");
  expect(print).toHaveBeenCalledTimes(1);

  press("I have the key on paper");
  await heading("Check the key");
  expect(document.title).not.toBe("Recovery key");
  expect(container.textContent).not.toContain(groups[0]);
});

// This page did not make the old key, so it does not know its number.
it.each(["UNTESTED", "ENROLLED"])(
  "replaces an older key: %s",
  async (state) => {
    answers["GET /api/vault"] = vaultWith(CODE, {
      id: OLD_KEY,
      kind: "RECOVERY_KEY",
      state,
    });
    await openStep();
    press(SHOW);
    await shownKey();
    screen.getByText("01.01.1970");
    screen.getByText(OLD_PAPER);
    expect(calls[0]?.body).toEqual({ kind: "RECOVERY_KEY", replaces: OLD_KEY });
  },
);

it.each(["internal_error", "check_expired", LOST])(
  "shows no key that the vault did not take, and tries again: %s",
  async (fault) => {
    await openStep();
    answers[PUT_KEY] = fault;
    press(SHOW);
    await screen.findByText("No key was made.");
    expect(screen.queryByRole("region", { name: "Recovery key" })).toBeNull();
    expect(screen.queryByText(OLD_PAPER)).toBeNull();
    answers[PUT_KEY] = { state: "USED" };
    // The service has the method of the first try. No paper has its key.
    answers["GET /api/vault"] = vaultWith(CODE, {
      id: NEW_KEY,
      kind: "RECOVERY_KEY",
      state: "UNTESTED",
    });
    press(SHOW);
    await shownKey();
    screen.getByText("Key no. 1, 01.01.1970");
    expect(screen.queryByText(OLD_PAPER)).toBeNull();
  },
);

it("counts the keys that this page has shown", async () => {
  await openStep();
  press(SHOW);
  await shownKey();
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  answers["GET /api/vault"] = vaultWith(CODE, {
    id: NEW_KEY,
    kind: "RECOVERY_KEY",
    state: "ENROLLED",
  });
  await heading(CONTINUE);
  unlock();
  await heading(KEY_FOR);
  press(SHOW);
  await shownKey();
  screen.getByText("Key no. 2, 01.01.1970");
  screen.getByText(OLD_PAPER);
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
  expect(calls).toEqual([]);
  unlock();
  await heading(KEY_FOR);
});

it("asks for the code again when the vault is closed", async () => {
  await openStep();
  answers["POST /api/vault/methods"] = "vault_locked";
  press(SHOW);
  await heading(CONTINUE);
  screen.getByText("Your session ended for safety.");
});

it("reads the vault again when another tab has started again", async () => {
  await openStep();
  answers["GET /api/vault"] = vaultWith();
  press(SHOW);
  await heading("Save the code that opens your vault");
  expect(calls).toEqual([]);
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
  answers[PUT_KEY] = "unlock_failed";
  unlock();
  await screen.findByText(
    "This key does not open your vault. Is it an older code? Enter the newest one.",
  );
  fireEvent.click(screen.getByText("This code is lost"));
  press("Start again");
  await heading("Save the code that opens your vault");
  expect(calls.at(-1)?.body).toEqual({ restart: true });
});

it("makes no key when another tab has ended the set-up", async () => {
  await openStep();
  answers["GET /api/vault"] = { ...vaultWith(CODE), state: "ACTIVE" };
  press("Show my recovery key");
  await waitFor(() => {
    expect(screen.queryByRole("heading", { name: KEY_FOR })).toBeNull();
  });
  expect(calls).toEqual([]);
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
