import { QueryClientProvider } from "@tanstack/react-query";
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
const CODE = /^(?:[0-9A-HJKMNP-TV-Z]{4}-){8}[0-9A-HJKMNP-TV-Z]{4}$/;

interface Call {
  /** Method and path. */
  name: string;
  body: unknown;
  key: string | null;
}

let calls: Call[];
/** What each call answers: a code of an error, or the JSON. */
let answers: Record<string, string | object>;
let lines: unknown[][];

function user(appState: string, ...roles: string[]): void {
  answers["GET /api/me"] = { appState, roles, version: "TEST-0.0.1" };
}

function vaultWith(...methods: { kind: string; state: string }[]): object {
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
    "GET /api/vault": vaultWith(),
    "POST /api/vault": vaultWith(),
    "POST /api/vault/methods": { id: METHOD },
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
    return Promise.resolve(answerOf(name));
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
  expect(document.activeElement).toBe(await heading("Check the code"));
  await screen.findByText("The next step is not ready yet.");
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
  answers["POST /api/vault/methods"] = { id: METHOD };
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
  screen.getByText(/^A code that you saved before is of no use now\./);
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
  expect(container.textContent).not.toMatch(
    /(setup|stepper|vault_code)\.[a-z]/,
  );
});
