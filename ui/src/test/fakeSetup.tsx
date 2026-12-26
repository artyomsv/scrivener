import { QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, screen } from "@testing-library/react";
import { type ReactElement, StrictMode } from "react";
import { MemoryRouter, useLocation } from "react-router";
import { expect, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { connectSession } from "../api/sessionPort";
import { SetupPage } from "../app/setup/SetupPage";
import { LiveRegions } from "../design/primitives/LiveRegions";
import type { Language } from "../i18n/language";
import { renderWithText } from "./renderWithText";
import { watchConsole } from "./watchConsole";

// The set-up with a tested vault code, for the tests of the steps 4 to 6. The service is a fake.

export const VAULT = "00000000-0000-4000-8000-000000000003";
const CODE_METHOD = "00000000-0000-4000-8000-000000000002";
export const NEW_KEY = "00000000-0000-4000-8000-000000000005";
export const CHECK = "00000000-0000-4000-8000-000000000001";
export const PUT_KEY = `PUT /api/vault/checks/${CHECK}/unlock-key`;
export const CONTINUE = "Continue with your set-up";
export const KEY_FOR = "Your recovery key opens the vault if the code is lost";
export const SHOW = "Show my recovery key";
/** V10 of part 01, section 21.2. The secret counts from 0, so nobody can use it. */
export const VAULT_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";
export const RECOVERY_KEY = VAULT_CODE.replace("FVAM", "PKBN");
/** No answer comes. */
export const LOST = "TEST no answer";
const GROUP = /^[0-9A-HJKMNP-TV-Z]{4}$/;

export const CODE = { id: CODE_METHOD, kind: "VAULT_CODE", state: "ACTIVE" };

interface Call {
  /** Method and path. */
  name: string;
  body: unknown;
  /** The ID of a fresh check. */
  checkId?: string;
}

interface Service {
  calls: Call[];
  /** What each call answers: a code of an error, the JSON, or a promise of the answer. */
  answers: Record<string, string | object>;
  /** The lines in the console. */
  lines: unknown[][];
}

export const service: Service = { calls: [], answers: {}, lines: [] };

export function vaultWith(...methods: object[]): object {
  return { id: VAULT, state: "SETUP", version: 1, methods };
}

export function keyMethod(state: string, id = NEW_KEY): object {
  return { id, kind: "RECOVERY_KEY", state };
}

export function user(appState: string): void {
  service.answers["GET /api/me"] = {
    appState,
    roles: [],
    version: "TEST-0.0.1",
  };
}

/** The answer to a new key: the number, or what is wrong with it. */
export function madeKey(more: object = { keyNumber: 1 }): void {
  service.answers["POST /api/vault/methods"] = {
    id: NEW_KEY,
    createdAt: "1970-01-01T12:00:00Z",
    ...more,
  };
}

function answerOf(name: string): Response | Promise<Response> {
  const answer = service.answers[name];
  if (answer instanceof Promise) return answer as Promise<Response>;
  if (answer instanceof Response) return answer.clone();
  if (typeof answer === "object") return Response.json(answer);
  return new Response(JSON.stringify({ code: answer ?? "internal_error" }), {
    status: 409,
    headers: { "Content-Type": "application/problem+json" },
  });
}

/** For "beforeEach". */
export function startService(): void {
  service.calls = [];
  service.lines = watchConsole();
  service.answers = {
    "GET /api/vault": vaultWith(CODE),
    "POST /api/vault": vaultWith(),
    "POST /api/vault/checks": { id: CHECK, vaultId: VAULT },
    [PUT_KEY]: { state: "USED" },
  };
  madeKey();
  user("SETUP");
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const name = `${init.method ?? "GET"} ${path}`;
    if (init.method !== "GET") {
      const { body } = init;
      const checkId = new Headers(init.headers).get("X-Docvault-Check");
      service.calls.push({
        name,
        body: typeof body === "string" ? JSON.parse(body) : null,
        ...(checkId === null ? {} : { checkId }),
      });
    }
    return service.answers[name] === LOST
      ? Promise.reject(new TypeError("TEST"))
      : Promise.resolve(answerOf(name));
  });
}

function PathNow(): ReactElement {
  return <p>{`TEST path ${useLocation().pathname}`}</p>;
}

export async function open(language: Language = "en"): Promise<HTMLElement> {
  const client = makeQueryClient();
  client.setQueryData(["login", "me"], service.answers["GET /api/me"]);
  const { container } = await renderWithText(
    <StrictMode>
      <QueryClientProvider client={client}>
        <LiveRegions>
          <MemoryRouter initialEntries={["/setup"]}>
            <SetupPage appName="TEST app" />
            <PathNow />
          </MemoryRouter>
        </LiveRegions>
      </QueryClientProvider>
    </StrictMode>,
    language,
  );
  return container;
}

export function press(name: string): void {
  fireEvent.click(screen.getByRole("button", { name }));
}

export function heading(name: string): Promise<HTMLElement> {
  return screen.findByRole("heading", { level: 2, name });
}

export function unlock(code = VAULT_CODE): void {
  fireEvent.input(screen.getByLabelText("Vault code"), {
    target: { value: code },
  });
  press("Unlock");
}

/** Enters the code in the dialog that asks before an action. */
export async function confirmWith(
  code: string,
  title = "Confirm with your key",
): Promise<void> {
  await screen.findByRole("dialog", { name: title });
  fireEvent.input(screen.getByLabelText("Vault code"), {
    target: { value: code },
  });
  press("Confirm");
}

/** Goes on with a tested code to the button for the key. */
export async function openStep(): Promise<HTMLElement> {
  const container = await open();
  await heading(CONTINUE);
  unlock();
  await heading(KEY_FOR);
  service.calls = [];
  return container;
}

/** The 9 groups on the sheet. */
export async function shownKey(): Promise<string[]> {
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
