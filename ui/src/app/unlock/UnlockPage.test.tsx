import { QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  fireEvent,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { StrictMode } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { CheckState, CheckView } from "../../api/generated";
import { makeQueryClient } from "../../api/queryClient";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import {
  dropLockReason,
  keepLockReason,
  readLockReason,
} from "../../session/returnPath";
import { endPageLock, setLockedPage } from "../../session/lockedPage";
import { isHeldByReact } from "../../test/heldByReact";
import { renderWithText } from "../../test/renderWithText";
import { watchConsole } from "../../test/watchConsole";
import { dropPendingFiles, sendFiles } from "../../session/pendingFiles";
import { UnlockPage } from "./UnlockPage";

// V10 and V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const FORM = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK";
const VAULT_CODE = `${FORM}-FVAM`;
const RECOVERY_KEY = `${FORM}-PKBN`;

const VAULT = "00000000-0000-4000-8000-000000000003";
const CHECK = "00000000-0000-4000-8000-000000000001";
const METHOD = "00000000-0000-4000-8000-000000000002";
const START = "POST /api/vault/checks";
const KEY = `PUT /api/vault/checks/${CHECK}/unlock-key`;

interface Fault {
  code: string;
  retryAfter?: number;
}

let appState: string;
let fault: Fault | undefined;
let calls: { name: string; body: unknown }[];
let lines: unknown[][];

function checkIn(state: CheckState): CheckView {
  return {
    id: CHECK,
    vaultId: VAULT,
    methodId: METHOD,
    purpose: "UNLOCK",
    expiresAt: "1970-01-01T00:00:00Z",
    state,
  };
}

function answerOf(name: string): Response {
  if (name === "GET /api/me") {
    return Response.json({ appState, roles: [], version: "TEST-0.0.1" });
  }
  if (name === START) return Response.json(checkIn("STARTED"));
  if (fault === undefined) {
    appState = "OPEN";
    return Response.json(checkIn("USED"));
  }
  const { code, retryAfter } = fault;
  const headers = new Headers({ "Content-Type": "application/problem+json" });
  if (retryAfter !== undefined) headers.set("Retry-After", String(retryAfter));
  return new Response(JSON.stringify({ code }), { status: 409, headers });
}

beforeEach(() => {
  appState = "LOCKED";
  fault = undefined;
  calls = [];
  lines = watchConsole();
  dropLockReason();
  endPageLock();
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const name = `${init.method ?? "GET"} ${path}`;
    if (init.method !== "GET") {
      const { body } = init;
      calls.push({
        name,
        body: typeof body === "string" ? JSON.parse(body) : body,
      });
    }
    return Promise.resolve(answerOf(name));
  });
});

afterEach(() => {
  vi.useRealTimers();
});

async function open(language: Language = "en"): Promise<HTMLElement> {
  const client = makeQueryClient();
  client.setQueryData(["login", "me"], { appState, roles: [] });
  const router = createMemoryRouter(
    [
      { path: "/unlock", element: <UnlockPage appName="TEST app" /> },
      { path: "/", element: <h1>TEST home</h1> },
    ],
    { initialEntries: ["/unlock"] },
  );
  const { container } = await renderWithText(
    <StrictMode>
      <QueryClientProvider client={client}>
        <LiveRegions>
          <RouterProvider router={router} />
        </LiveRegions>
      </QueryClientProvider>
    </StrictMode>,
    language,
  );
  return container;
}

function field(): HTMLInputElement {
  return screen.getByLabelText("Vault code");
}

function enter(code: string): void {
  fireEvent.input(field(), { target: { value: code } });
  fireEvent.click(screen.getByRole("button", { name: "Unlock" }));
}

async function enterAndFail(next: Fault): Promise<void> {
  fault = next;
  await open();
  enter(VAULT_CODE);
}

it("sends only the unlock key, tells the other tabs and goes to the home page", async () => {
  const told = vi.fn();
  const otherTab = new BroadcastChannel("docvault");
  otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
    told(data);
  };
  const container = await open();
  enter(VAULT_CODE);
  expect(isHeldByReact(container, VAULT_CODE)).toBe(false);
  await screen.findByText("Opening the vault...");
  await screen.findByRole("heading", { name: "TEST home" });
  expect(calls.map(({ name }) => name)).toEqual([START, KEY]);
  expect(calls[0]?.body).toEqual({
    purpose: "UNLOCK",
    methodKind: "VAULT_CODE",
  });
  expect((calls[1]?.body as Uint8Array).length).toBe(32);
  await waitFor(() => {
    expect(told.mock.calls).toEqual([[{ type: "opened" }]]);
  });
  otherTab.close();
  expect(lines).toEqual([]);
});

it("waits for a running lock call, which would delete the cookie of the new session", async () => {
  await open();
  act(() => {
    setLockedPage({ isLocked: true, call: { state: "RUNNING" } });
  });
  enter(VAULT_CODE);
  await screen.findByText("Opening the vault...");
  await act(() => Promise.resolve());
  expect(calls).toEqual([]);
  act(() => {
    setLockedPage({ isLocked: true, call: { state: "DONE" } });
  });
  await screen.findByRole("heading", { name: "TEST home" });
  expect(calls.map(({ name }) => name)).toEqual([START, KEY]);
});

it("a recovery key in this field works too", async () => {
  await open();
  enter(RECOVERY_KEY);
  await screen.findByRole("heading", { name: "TEST home" });
  expect(calls[0]?.body).toEqual({
    purpose: "UNLOCK",
    methodKind: "RECOVERY_KEY",
  });
});

function keyFields(): HTMLInputElement[] {
  return within(
    screen.getByRole("group", { name: "Recovery key" }),
  ).getAllByRole<HTMLInputElement>("textbox");
}

async function openKeyFields(): Promise<void> {
  fireEvent.click(screen.getByRole("button", { name: "Use the recovery key" }));
  await screen.findByText("Type the recovery key from your paper.");
  expect(document.activeElement).toBe(keyFields()[0]);
}

function enterKey(key: string): void {
  fireEvent.paste(document.activeElement ?? document.body, {
    clipboardData: { getData: () => key },
  });
  fireEvent.click(
    screen.getByRole("button", { name: "Unlock with the recovery key" }),
  );
}

it.each([
  ["RECOVERY_KEY", RECOVERY_KEY],
  ["VAULT_CODE", VAULT_CODE],
])("the 9 fields take a key of the kind %s", async (methodKind, key) => {
  await open();
  await openKeyFields();
  enterKey(key);
  await screen.findByText("Opening the vault...");
  await screen.findByRole("heading", { name: "TEST home" });
  expect(calls.map(({ name }) => name)).toEqual([START, KEY]);
  expect(calls[0]?.body).toEqual({ purpose: "UNLOCK", methodKind });
  expect(lines).toEqual([]);
});

it.each([
  ["unlock_failed", "Is it an older paper? Use the newest one."],
  ["check_expired", "Enter the key again."],
])("%s of a recovery key: speaks of the key", async (code, sentence) => {
  fault = { code };
  await open();
  await openKeyFields();
  enterKey(RECOVERY_KEY);
  await screen.findByText(sentence);
  await waitFor(() => {
    expect(document.activeElement).toBe(keyFields()[0]);
  });
  expect(keyFields().every(({ value }) => value === "")).toBe(true);
});

it.each([
  ["a vault code in the 9 fields", VAULT_CODE, "Is it an older code?"],
  ["a recovery key in the 9 fields", RECOVERY_KEY, "Is it an older paper?"],
])(
  "a refusal speaks of the key and not of its field: %s",
  async (_title, key, help) => {
    fault = { code: "unlock_failed" };
    await open();
    await openKeyFields();
    enterKey(key);
    await screen.findByText(help, { exact: false });
  },
);

it("a refused recovery key in the field of the code speaks of the paper", async () => {
  await open();
  fault = { code: "unlock_failed" };
  enter(RECOVERY_KEY);
  await screen.findByText("Is it an older paper? Use the newest one.");
});

it("goes back to the vault code without the last fault", async () => {
  fault = { code: "unlock_failed" };
  await open();
  await openKeyFields();
  enterKey(RECOVERY_KEY);
  await screen.findByText("This key does not open your vault.");
  fireEvent.click(
    await screen.findByRole("button", { name: "Use the vault code" }),
  );
  expect(document.activeElement).toBe(field());
  expect(screen.queryByText("This key does not open your vault.")).toBeNull();
  expect(screen.queryByRole("group", { name: "Recovery key" })).toBeNull();
});

it.each([
  ["Use the recovery key", () => Promise.resolve(), enter, VAULT_CODE],
  ["Use the vault code", openKeyFields, enterKey, RECOVERY_KEY],
] as const)(
  "is not there while a check runs: %s",
  async (name, start, send, key) => {
    await open();
    await start();
    screen.getByRole("button", { name });
    act(() => {
      setLockedPage({ isLocked: true, call: { state: "RUNNING" } });
    });
    send(key);
    // At once, and not only when the first request goes out.
    expect(screen.queryByRole("button", { name })).toBeNull();
    await screen.findByText("Opening the vault...");
    expect(screen.queryByRole("button", { name })).toBeNull();
    act(() => {
      setLockedPage({ isLocked: true, call: { state: "DONE" } });
    });
    await screen.findByRole("heading", { name: "TEST home" });
  },
);

it("a mistake in the code stops before the first request", async () => {
  await open();
  enter(FORM);
  await screen.findByText("The check group is missing: the last 4 characters.");
  expect(calls).toEqual([]);
});

it.each([
  ["unlock_failed", "This key does not open your vault."],
  ["check_expired", "The time was over."],
  ["not_found", "The time was over."],
  ["vault_capacity_reached", "Too many vaults are open at the moment."],
  ["too_many_requests", "Too many tries. Wait some minutes."],
  ["TEST_unknown", "Something went wrong."],
])("%s: says it and gives an empty field", async (code, sentence) => {
  await enterAndFail({ code });
  await screen.findByText(sentence, { exact: false, selector: "strong" });
  await waitFor(() => {
    expect(document.activeElement).toBe(field());
  });
  expect(field().value).toBe("");
  expect(field().getAttribute("aria-invalid")).not.toBe("true");
  fault = undefined;
  enter(VAULT_CODE);
  await screen.findByRole("heading", { name: "TEST home" });
  // The service takes a check only once, so each try has its own.
  expect(calls.map(({ name }) => name)).toEqual([START, KEY, START, KEY]);
});

it("too many tries: the focus on the heading stays there at the end", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  await enterAndFail({ code: "too_many_requests", retryAfter: 90 });
  const heading = screen.getByRole("heading", { name: "Unlock your vault" });
  await waitFor(() => {
    expect(document.activeElement).toBe(heading);
  });
  await act(() => vi.advanceTimersByTimeAsync(92_000));
  field();
  screen.getByText("You can try again now.");
  expect(document.activeElement).toBe(heading);
});

it("too many tries: counts the minutes, and then the field comes back", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  await enterAndFail({ code: "too_many_requests", retryAfter: 90 });
  await screen.findByText("Too many tries.");
  screen.getByText("Wait 2 minutes.");
  screen.getByText("Possible again in 2 minutes.");
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  const button = screen.getByRole("button", { name: "Unlock" });
  expect(button.getAttribute("aria-disabled")).toBe("true");
  expect(document.activeElement).toBe(
    screen.getByRole("heading", { name: "Unlock your vault" }),
  );
  const { length } = calls;
  fireEvent.click(button);
  expect(calls).toHaveLength(length);

  await act(() => vi.advanceTimersByTimeAsync(40_000));
  screen.getByText("Possible again in 1 minute.");
  act(() => {
    button.focus();
  });
  await act(() => vi.advanceTimersByTimeAsync(52_000));
  expect(field().value).toBe("");
  expect(document.activeElement).toBe(field());
  screen.getByText("You can try again now.");
  expect(screen.queryByText("Too many tries.")).toBeNull();
});

it("a damaged list of keys leaves no way to go on", async () => {
  await enterAndFail({ code: "method_list_damaged" });
  await screen.findByText("The list of your keys was changed in a wrong way.");
  screen.getByText("No button repairs this. The vault stays closed.");
  expect(screen.queryByLabelText("Vault code")).toBeNull();
});

it.each([
  ["IDLE", "Locked after 15 minutes without activity."],
  ["USER_LOCK", "You locked your vault."],
] as const)("says once why the vault is locked: %s", async (reason, text) => {
  keepLockReason(reason);
  await open();
  screen.getByText(text);
  expect(readLockReason()).toBeNull();
});

it("has all texts in German", async () => {
  keepLockReason("USER_LOCK");
  const container = await open("de");
  screen.getByRole("heading", { name: "Tresor entsperren" });
  const noKey = /(unlock|vault_code|recovery_key|fresh)\.[a-z]/;
  expect(container.textContent).not.toMatch(noKey);
  fireEvent.click(
    screen.getByRole("button", {
      name: "Wiederherstellungsschlüssel verwenden",
    }),
  );
  await screen.findByRole("button", {
    name: "Mit diesem Schlüssel entsperren",
  });
  expect(container.textContent).not.toMatch(noKey);
});

it.each([
  ["en", "2 files wait to be sent. They go on after the unlock."],
  [
    "de",
    "2 Dateien warten auf das Senden. Nach dem Entsperren geht es weiter.",
  ],
] as const)(
  "says how many files wait to be sent, and names none: %s",
  async (language, sentence) => {
    // A lock stopped them. A refused file waits for nothing.
    setLockedPage({ isLocked: true });
    const file = (name: string) => new File(["%PDF-"], name);
    sendFiles(
      [
        { file: file("CANARY-1.pdf"), mediaType: "application/pdf" },
        { file: file("CANARY-2.pdf"), mediaType: "application/pdf" },
        {
          file: file("CANARY-3.pdf"),
          problem: { status: 0, code: "file_empty" },
        },
      ],
      "TEST-mark",
    );
    try {
      const page = await open(language);
      expect(screen.getByText(sentence)).toBeTruthy();
      expect(page.textContent).not.toContain("CANARY");
    } finally {
      dropPendingFiles();
    }
  },
);

it("says nothing about files when none waits", async () => {
  const page = await open();
  expect(page.textContent).not.toMatch(/files? waits?/);
});
