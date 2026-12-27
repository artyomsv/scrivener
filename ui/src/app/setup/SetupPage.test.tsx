import { type QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { StrictMode } from "react";
import { MemoryRouter } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../../api/queryClient";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import { isHeldByReact } from "../../test/heldByReact";
import { renderWithText } from "../../test/renderWithText";
import { watchConsole } from "../../test/watchConsole";
import { SetupPage } from "./SetupPage";

const VAULT = "00000000-0000-4000-8000-000000000003";
const METHOD = "00000000-0000-4000-8000-000000000002";
const CHECK = "00000000-0000-4000-8000-000000000001";
const SAVE = "Save the code that opens your vault";
const GONE = "Your code cannot be shown again";
const ENTER = "Enter the code that you saved";
const KEY_FOR = "Your recovery key opens the vault if the code is lost";
const KEY = `PUT /api/vault/checks/${CHECK}/unlock-key`;
const CODE = /^(?:[0-9A-HJKMNP-TV-Z]{4}-){8}[0-9A-HJKMNP-TV-Z]{4}$/;

// V10 and V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const FORM = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK";
const OTHER_CODE = `${FORM}-FVAM`;
const RECOVERY_KEY = `${FORM}-PKBN`;

const MADE = { id: METHOD, createdAt: "1970-01-01T12:00:00Z" };

interface Call {
  /** Method and path. */
  name: string;
  body: unknown;
  key: string | null;
}

let calls: Call[];
/** What each call answers: a code of an error, or the JSON. LOST: no answer comes. */
let answers: Record<string, string | object>;
let lines: unknown[][];
const LOST = "TEST no answer";
/** The name of a call that waits for `answerNow`. */
let held: string | undefined;
let answerNow: () => void;
let client: QueryClient;

function user(appState: string, ...roles: string[]): void {
  answers["GET /api/me"] = { appState, roles, version: "TEST-0.0.1" };
}

function vaultWith(
  ...methods: { id?: string; kind: string; state: string }[]
): object {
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
  held = undefined;
  lines = watchConsole();
  answers = {
    "GET /api/vault": vaultWith(),
    "POST /api/vault": vaultWith(),
    "POST /api/vault/methods": MADE,
    "POST /api/vault/checks": { id: CHECK, vaultId: VAULT },
    [`PUT /api/vault/checks/${CHECK}/unlock-key`]: { state: "USED" },
  };
  user("NO_VAULT");
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const name = `${init.method ?? "GET"} ${path}`;
    if (init.method !== "GET") {
      calls.push({
        name,
        body: typeof init.body === "string" ? JSON.parse(init.body) : null,
        key: new Headers(init.headers).get("Idempotency-Key"),
      });
    }
    if (name === held) {
      return new Promise((resolve) => {
        answerNow = () => {
          resolve(answerOf(name));
        };
      });
    }
    return answers[name] === LOST
      ? Promise.reject(new TypeError("TEST"))
      : Promise.resolve(answerOf(name));
  });
});

async function open(language: Language = "en"): Promise<HTMLElement> {
  client = makeQueryClient();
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

async function shownCode(): Promise<string> {
  const field =
    await screen.findByLabelText<HTMLInputElement>("New vault code");
  await waitFor(() => {
    expect(field.value).toMatch(CODE);
  });
  return field.value;
}

function names(): string[] {
  return calls.map(({ name }) => name);
}

it("shows the code only after the click, and React never has it", async () => {
  const container = await open();
  await heading("What happens with your papers");
  press("I have read this");
  expect(document.activeElement).toBe(await heading(SAVE));
  expect(calls).toEqual([]);
  expect(screen.queryByLabelText("New vault code")).toBeNull();

  press("Show my vault code");
  const code = await shownCode();
  expect(names()).toEqual(["POST /api/vault", "POST /api/vault/methods"]);
  expect(calls[0]?.body).toEqual({});
  expect(document.activeElement).toBe(await heading(SAVE));
  const sheet = screen.getByRole("region", { name: "Vault code" });
  const groups = [...(sheet.querySelector("p")?.children ?? [])];
  // Not "toBe(code)": a red test would print it.
  expect(groups.map((group) => group.textContent).join("-") === code).toBe(
    true,
  );
  expect(isHeldByReact(container, code)).toBe(false);
  const attributes = [...container.querySelectorAll("*")].flatMap((element) =>
    [...element.attributes].map(({ value }) => value),
  );
  expect(attributes.some((value) => value.includes(code))).toBe(false);

  press("I have saved the code");
  expect(document.activeElement).toBe(await heading(ENTER));
  expect(names().slice(2)).toEqual([
    "POST /api/vault/checks",
    `PUT /api/vault/checks/${CHECK}/unlock-key`,
  ]);
  expect(calls[2]?.body).toEqual({
    purpose: "ENROL_METHOD",
    methodKind: "VAULT_CODE",
    methodId: METHOD,
  });
  expect(container.textContent.includes(code.slice(0, 4))).toBe(false);
  expect(lines).toEqual([]);
});

it("a second try makes no second vault and has the same key", async () => {
  answers["POST /api/vault/methods"] = "internal_error";
  await open();
  press("I have read this");
  press("Show my vault code");
  await screen.findByText("No code was made.");
  expect(screen.queryByLabelText("New vault code")).toBeNull();
  answers["POST /api/vault/methods"] = MADE;
  press("Show my vault code");
  await shownCode();
  expect(names()).toEqual([
    "POST /api/vault",
    "POST /api/vault/methods",
    "POST /api/vault/methods",
  ]);
  expect(calls[1]?.key).not.toBeNull();
  expect(calls[2]?.key).toBe(calls[1]?.key);
});

it("goes on with an empty vault", async () => {
  user("SETUP");
  await open();
  await heading(SAVE);
  press("Show my vault code");
  await shownCode();
  expect(names()).toEqual(["POST /api/vault/methods"]);
});

it("a code that was shown before is gone, and a new start says so", async () => {
  user("SETUP");
  answers["GET /api/vault"] = vaultWith({
    kind: "VAULT_CODE",
    state: "UNTESTED",
  });
  await open();
  await heading(GONE);
  screen.getByText(/^Did you save a code before\? Keep it until a new code/);
  press("Start again");
  await heading(SAVE);
  expect(calls.map(({ name, body }) => [name, body])).toEqual([
    ["POST /api/vault", { restart: true }],
  ]);
});

it("another tab has made the vault", async () => {
  answers["POST /api/vault"] = "vault_exists";
  await open();
  press("I have read this");
  press("Show my vault code");
  await heading(GONE);
  answers["POST /api/vault"] = vaultWith();
  press("Start again");
  await heading(SAVE);
  // The service refuses the same key with another body.
  expect(calls[1]?.key).not.toBe(calls[0]?.key);
});

it("starts again when only the answer to the first request got lost", async () => {
  answers["POST /api/vault"] = LOST;
  await open();
  press("I have read this");
  press("Show my vault code");
  await screen.findByText("No code was made.");

  // The service has made the vault. The page learns it from another answer.
  user("SETUP");
  answers["POST /api/vault"] = vaultWith();
  await act(async () => {
    await client.invalidateQueries({ queryKey: ["login", "me"] });
    // The page hears of the answer in the next task.
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  press("Show my vault code");
  await shownCode();
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  await heading(GONE);
  press("Start again");
  await heading(SAVE);

  const posts = calls.filter(({ name }) => name === "POST /api/vault");
  expect(posts.map(({ body }) => body)).toEqual([{}, { restart: true }]);
  // The service refuses the same key with another body.
  expect(posts[1]?.key).not.toBe(posts[0]?.key);
  press("Show my vault code");
  await shownCode();
});

it("another tab has made the method", async () => {
  answers["POST /api/vault/methods"] = "state_conflict";
  await open();
  press("I have read this");
  press("Show my vault code");
  await heading(GONE);
});

it("another tab has started again", async () => {
  answers["POST /api/vault/checks"] = "state_conflict";
  await open();
  press("I have read this");
  press("Show my vault code");
  await shownCode();
  press("I have saved the code");
  await heading(GONE);
});

/** A user who saved the code and comes back. */
async function openCheck(): Promise<HTMLElement> {
  user("SETUP");
  answers["GET /api/vault"] = vaultWith({
    id: METHOD,
    kind: "VAULT_CODE",
    state: "ENROLLED",
  });
  const container = await open();
  await heading(ENTER);
  return container;
}

function codeField(): HTMLInputElement {
  return screen.getByLabelText("Vault code");
}

function enter(code: string, button = "Check the code"): void {
  fireEvent.input(codeField(), { target: { value: code } });
  press(button);
}

it("T-VCO-05 tests the code from an empty field", async () => {
  const container = await open();
  press("I have read this");
  press("Show my vault code");
  const code = await shownCode();
  const oldField = screen.getByLabelText("New vault code");
  press("I have saved the code");
  await heading(ENTER);
  expect(codeField()).not.toBe(oldField);
  // Not "toBe" with the value: a red test would print the code.
  expect(codeField().value === "").toBe(true);
  expect(codeField().autocomplete).toBe("current-password");
  expect(isHeldByReact(container, code)).toBe(false);

  enter(code);
  await heading(KEY_FOR);
  expect(names().slice(4)).toEqual(["POST /api/vault/checks", KEY]);
  expect(calls[4]?.body).toEqual({
    purpose: "TEST_METHOD",
    methodKind: "VAULT_CODE",
    methodId: METHOD,
  });
  expect(isHeldByReact(container, code)).toBe(false);
  expect(lines).toEqual([]);
});

it("another code does not pass, and the user tries again", async () => {
  await openCheck();
  answers[KEY] = "method_test_failed";
  enter(OTHER_CODE);
  await screen.findByText("The code did not open the vault.");
  await waitFor(() => {
    expect(document.activeElement).toBe(codeField());
  });
  expect(codeField().value).toBe("");
  answers[KEY] = { state: "USED" };
  enter(OTHER_CODE, "Try again");
  await heading(KEY_FOR);
  expect(calls[0]?.body).toMatchObject({ methodId: METHOD });
});

it("a mistake or a recovery key in the field sends nothing", async () => {
  await openCheck();
  enter(`${OTHER_CODE.slice(0, -1)}N`);
  await screen.findByText(/^There is a mistake in the code\./);
  enter(RECOVERY_KEY);
  await screen.findByText("This is your recovery key, not your vault code.");
  expect(calls).toEqual([]);
});

it.each([
  ["check_expired", "The time was over. Enter the code again."],
  ["internal_error", /^Something went wrong\./],
  ["too_many_requests", /^Too many tries\./],
  [LOST, /^The server cannot be reached\./],
])("%s stands below the field", async (code, sentence) => {
  await openCheck();
  answers[KEY] = code;
  enter(OTHER_CODE);
  await screen.findByText(sentence);
  await heading(ENTER);
});

function tested(): object {
  return vaultWith({ id: METHOD, kind: "VAULT_CODE", state: "ACTIVE" });
}

const ENDED = "Your session ended for safety";
const CONTINUE = "Continue with your set-up";

it("the vault closed before the test, so the set-up starts again", async () => {
  await openCheck();
  answers["POST /api/vault/checks"] = "vault_locked";
  enter(OTHER_CODE);
  const ended = await heading(ENDED);
  expect(document.activeElement).toBe(ended);
  press("Start again");
  await heading(SAVE);
  expect(calls[1]?.body).toEqual({ restart: true });
});

it("the vault closed after another tab tested the code, so the code stays", async () => {
  await openCheck();
  answers["POST /api/vault/checks"] = "vault_locked";
  answers["GET /api/vault"] = tested();
  enter(OTHER_CODE);
  const next = await heading(CONTINUE);
  screen.getByText("Your session ended for safety.");
  expect(document.activeElement).toBe(next);
});

it("a closed vault that cannot be read shows the error, and no wrong end", async () => {
  await openCheck();
  answers["POST /api/vault/checks"] = "vault_locked";
  answers["GET /api/vault"] = "internal_error";
  enter(OTHER_CODE);
  await screen.findByText("This step cannot be shown.");
  expect(screen.queryByRole("heading", { name: ENDED })).toBeNull();
  answers["GET /api/vault"] = tested();
  press("Try again");
  await heading(CONTINUE);
});

it("a change in another tab: says why the field is empty, until the next try", async () => {
  await openCheck();
  answers[KEY] = "state_conflict";
  enter(OTHER_CODE);
  await screen.findByText("The vault has changed.");
  const title = await heading(ENTER);
  expect(document.activeElement).toBe(title);
  // For a screen reader. StrictMode says it two times, because it runs each new effect twice.
  await screen.findAllByText(/^The vault has changed\. Another tab/);
  await screen.findByText(`Step 3 of 6: Check the code. ${ENTER}`);
  answers[KEY] = "method_test_failed";
  enter(OTHER_CODE);
  await screen.findByText("The code did not open the vault.");
  expect(screen.queryByText("The vault has changed.")).toBeNull();
});

it.each(["not_found", "state_conflict", "unlock_failed"])(
  "%s: reads the vault again",
  async (code) => {
    await openCheck();
    answers[KEY] = code;
    answers["GET /api/vault"] = tested();
    enter(OTHER_CODE);
    await heading(CONTINUE);
    screen.getByText("Your vault code is tested and stays.");
  },
);

it("makes a new code in a new vault for a code that was not saved", async () => {
  await openCheck();
  answers[KEY] = "method_test_failed";
  enter(OTHER_CODE);
  await screen.findByText("The code did not open the vault.");
  press("Make a new code");
  const title = await heading(SAVE);
  expect(document.activeElement).toBe(title);
  expect(calls[2]?.body).toEqual({ restart: true });
  answers[KEY] = { state: "USED" };
  press("Show my vault code");
  await shownCode();
  press("I have saved the code");
  await heading(ENTER);
  expect(screen.queryByText("The code did not open the vault.")).toBeNull();
});

it("an old tab does not delete a code that another tab has tested", async () => {
  await openCheck();
  answers["GET /api/vault"] = tested();
  press("Make a new code");
  await heading(CONTINUE);
  expect(calls).toEqual([]);
});

it("a new code that fails keeps the step, and blocks the test only until then", async () => {
  await openCheck();
  held = "POST /api/vault";
  answers[held] = "internal_error";
  press("Make a new code");
  await waitFor(() => {
    expect(names()).toEqual(["POST /api/vault"]);
  });
  expect(codeField().disabled).toBe(true);
  fireEvent.submit(codeField());
  answerNow();
  await screen.findByText("No code was made.");
  expect(codeField().disabled).toBe(false);
  await heading(ENTER);
  expect(names()).toEqual(["POST /api/vault"]);
});

it("offers no new code while a test runs", async () => {
  await openCheck();
  held = KEY;
  enter(OTHER_CODE);
  await waitFor(() => {
    expect(names()).toContain(KEY);
  });
  expect(screen.queryByRole("button", { name: "Make a new code" })).toBeNull();
  answerNow();
  await heading(KEY_FOR);
});

it("puts the code back after a fault", async () => {
  answers["POST /api/vault/checks"] = "internal_error";
  await open();
  press("I have read this");
  press("Show my vault code");
  const code = await shownCode();
  press("I have saved the code");
  await screen.findByText("Something went wrong.", { exact: false });
  expect((await shownCode()) === code).toBe(true);
});

it("forgets the code when the page is left, so Back does not show it", async () => {
  await open();
  press("I have read this");
  press("Show my vault code");
  await shownCode();
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  expect(screen.queryByLabelText("New vault code")).toBeNull();
  await heading(GONE);
});

it("says when the vault cannot be read, and tries again", async () => {
  user("SETUP");
  answers["GET /api/vault"] = "internal_error";
  await open();
  await screen.findByText("This step cannot be shown.");
  answers["GET /api/vault"] = vaultWith();
  press("Try again");
  await heading(SAVE);
});

it("copies the code and the user name", async () => {
  const writeText = vi.fn<(text: string) => Promise<void>>();
  writeText.mockResolvedValue(undefined);
  vi.stubGlobal("navigator", { clipboard: { writeText } });
  await open();
  press("I have read this");
  press("Show my vault code");
  const code = await shownCode();
  press("Copy the user name");
  await screen.findAllByText("The user name is in the clipboard.");
  expect(writeText.mock.calls).toEqual([["TEST app vault"]]);
  press("Copy the code");
  await screen.findAllByText("The code is in the clipboard.");
  expect(writeText.mock.calls[1]?.[0] === code).toBe(true);
  writeText.mockRejectedValue(new Error("TEST"));
  press("Copy the code");
  await screen.findAllByText(/^The browser did not copy it\./);
});

it("has a way to the admin pages only for a role", async () => {
  user("NO_VAULT", "operator");
  await open();
  const link = screen.getByRole("link", { name: "Admin" });
  expect(link.getAttribute("href")).toBe("/admin/operations");
});

it("has all texts in German", async () => {
  const container = await open("de");
  await heading("Was mit Ihren Unterlagen geschieht");
  press("Ich habe das gelesen");
  press("Meinen Tresorcode anzeigen");
  await screen.findByLabelText("Neuer Tresorcode");
  const keys = /(setup|stepper|vault_code)\.[a-z]/;
  expect(container.textContent).not.toMatch(keys);
  press("Ich habe den Code gespeichert");
  await heading("Geben Sie den gespeicherten Code ein");
  expect(container.textContent).not.toMatch(keys);
});
