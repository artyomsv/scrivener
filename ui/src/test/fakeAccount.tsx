import {
  type QueryClient,
  QueryClientProvider,
  useQuery,
} from "@tanstack/react-query";
import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { expect, onTestFinished, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { connectSession } from "../api/sessionPort";
import { AccountPage } from "../app/account/AccountPage";
import { listenForLocks } from "../app/pageLockEvents";
import { AppPages, jumpWith, makeRoutes } from "../app/router";
import { meQuery } from "../app/startQueries";
import { registerStartReactions } from "../app/startReactions";
import { LiveRegions } from "../design/primitives/LiveRegions";
import type { Language } from "../i18n/language";
import { openPeriod } from "../session/openPeriod";
import { CHECK, PUT_KEY, VAULT } from "./fakeSetup";
import { renderWithText } from "./renderWithText";

// The page P27 with the answers of part 03, section 9. The service is a fake.

export const ASK = "POST /api/account/deletion";
export const CANCEL = "DELETE /api/account/deletion";
export const PATH = "/settings/account";
export const DUE = "1970-01-08T12:00:00Z";
/** No answer comes. */
export const LOST = "TEST no answer";

const ACCOUNT = {
  language: "en",
  monthLimitMicros: 0,
  maxMonthLimitMicros: 0,
};
export const ACTIVE = { ...ACCOUNT, state: "ACTIVE" };
export const PLANNED = {
  ...ACCOUNT,
  state: "CLOSING",
  deletion: { state: "PLANNED", dueAt: DUE },
};
export const RUNNING = {
  ...ACCOUNT,
  state: "CLOSING",
  deletion: { state: "RUNNING", dueAt: DUE },
};

interface Sent {
  name: string;
  key: string | null;
  check: string | null;
}

interface FakeAccount {
  client: QueryClient;
  /** Each call that changes something, in its order. */
  sent: Sent[];
  /** JSON, a refusal, or LOST. A function gives a new answer for each call. */
  answers: Record<string, unknown>;
}

export const fake: FakeAccount = {
  client: makeQueryClient(),
  sent: [],
  answers: {},
};

export function refusal(code: string, status: number): Response {
  return new Response(JSON.stringify({ code }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
}

/** What the service says about the person and the account. */
export function account(
  appState: string,
  view: object = ACTIVE,
  login: { loginMark?: string; email?: string } = {},
): void {
  fake.answers["GET /api/me"] = {
    appState,
    roles: [],
    version: "TEST-0.0.1",
    // The service sends it with each login.
    loginMark: "TEST-mark",
    ...login,
  };
  fake.answers["GET /api/account"] = view;
}

export function flags(...features: string[]): void {
  fake.answers["GET /api/public-config"] = { features, appName: "TEST app" };
}

async function answerOf(name: string): Promise<Response> {
  let answer = fake.answers[name];
  if (typeof answer === "function") answer = (answer as () => unknown)();
  answer = await answer;
  if (answer === undefined || answer === LOST) throw new TypeError("TEST");
  return answer instanceof Response ? answer.clone() : Response.json(answer);
}

/** For "beforeEach". */
export function startAccount(): void {
  fake.client = makeQueryClient();
  fake.sent = [];
  fake.answers = {
    "POST /api/vault/checks": { id: CHECK, vaultId: VAULT },
    [PUT_KEY]: { state: "PASSED" },
  };
  account("OPEN");
  flags("account-deletion");
  connectSession({ openPeriod });
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const method = init.method ?? "GET";
    const name = `${method} ${path}`;
    if (method !== "GET") {
      const headers = new Headers(init.headers);
      fake.sent.push({
        name,
        key: headers.get("Idempotency-Key"),
        check: headers.get("X-Docvault-Check"),
      });
    }
    const stopped = new Promise<never>((_, reject) => {
      init.signal?.addEventListener("abort", () => {
        reject(new DOMException("TEST", "AbortError"));
      });
    });
    return Promise.race([answerOf(name), stopped]);
  });
}

/** In the app, the guard around each page asks who the user is. */
function Guarded(): ReactElement {
  useQuery(meQuery);
  return <AccountPage />;
}

export async function openAccount(language: Language = "en") {
  await fake.client.query(meQuery);
  const router = createMemoryRouter(
    [
      { path: PATH, element: <Guarded /> },
      { path: "*", element: null },
    ],
    { initialEntries: [PATH] },
  );
  await renderWithText(
    <QueryClientProvider client={fake.client}>
      <LiveRegions>
        <RouterProvider router={router} useTransitions={false} />
      </LiveRegions>
    </QueryClientProvider>,
    language,
  );
  return router;
}

/** The whole app on the page P27, with its reactions to the service and to the other tabs. */
export async function openApp(language: Language = "en") {
  const router = createMemoryRouter(makeRoutes(), { initialEntries: [PATH] });
  const jump = jumpWith(router, fake.client);
  onTestFinished(registerStartReactions(fake.client, jump));
  onTestFinished(listenForLocks(fake.client));
  await renderWithText(
    <LiveRegions>
      <QueryClientProvider client={fake.client}>
        <AppPages router={router} />
      </QueryClientProvider>
    </LiveRegions>,
    language,
  );
  return router;
}

export function button(name: string): HTMLElement {
  return screen.getByRole("button", { name });
}

export function pressButton(name: string): void {
  fireEvent.click(button(name));
}

/** The names of the calls that ask for the deletion or cancel it. */
export function asked(): string[] {
  return fake.sent
    .map(({ name }) => name)
    .filter((name) => name === ASK || name === CANCEL);
}

/** The button waits 0.7 s after it came, and longer for its word. */
export async function untilOn(name: string): Promise<void> {
  await waitFor(
    () => {
      expect(button(name).getAttribute("aria-disabled")).toBeNull();
    },
    { timeout: 3000 },
  );
}

export function typeWord(word: string): void {
  fireEvent.change(screen.getByRole("textbox"), { target: { value: word } });
}

/** All answers that are on their way have come. */
export async function settle(): Promise<void> {
  await act(() => new Promise((resolve) => setTimeout(resolve, 20)));
}
