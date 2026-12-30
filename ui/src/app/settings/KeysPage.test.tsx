import { QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { makeQueryClient } from "../../api/queryClient";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import { endPageLock } from "../../session/lockedPage";
import { lockPage } from "../../session/lockPage";
import { openPeriod } from "../../session/openPeriod";
import { takeReturnPath } from "../../session/returnPath";
import { renderWithText } from "../../test/renderWithText";
import { RETURN_PATHS } from "../pages";
import { meQuery } from "../startQueries";
import { watchServer } from "../watchServer";
import { KeysPage } from "./KeysPage";

const DAY = "1970-01-10T12:00:00Z";
const CODE_ID = "00000000-0000-4000-8000-000000000002";
const KEY_ID = "00000000-0000-4000-8000-000000000005";
const RENAME = `PATCH /api/vault/methods/${CODE_ID}`;
const LOCKED_TEXT = "Unlock to see names and change keys.";

const CODE = {
  id: CODE_ID,
  kind: "VAULT_CODE",
  state: "ACTIVE",
  createdAt: DAY,
  lastUsedAt: "1970-04-01T12:00:00Z",
  label: "TEST drawer",
};
const KEY = {
  id: KEY_ID,
  kind: "RECOVERY_KEY",
  state: "ACTIVE",
  createdAt: DAY,
  keyNumber: 3,
};

let answers: Record<string, Response | object> = {};
let sent: unknown[] = [];
let client = makeQueryClient();

function vault(...methods: object[]): void {
  answers["GET /api/vault"] = { state: "ACTIVE", methods };
}

function user(appState: string): void {
  answers["GET /api/me"] = { appState, roles: [], version: "TEST-0.0.1" };
}

function refusal(code: string, status: number): Response {
  return new Response(JSON.stringify({ code }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
}

beforeEach(() => {
  client = makeQueryClient();
  sent = [];
  answers = {};
  user("OPEN");
  vault(CODE, KEY);
  connectSession({ openPeriod });
  vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
    const name = `${init.method ?? "GET"} ${path}`;
    if (typeof init.body === "string") {
      sent.push([name, JSON.parse(init.body)]);
    }
    const answer = answers[name];
    if (answer === undefined) return Promise.reject(new TypeError("TEST"));
    // An answer can also be a promise.
    const ready = Promise.resolve(answer).then((each) =>
      each instanceof Response ? each.clone() : Response.json(each),
    );
    const stopped = new Promise<never>((_, reject) => {
      init.signal?.addEventListener("abort", () => {
        reject(new DOMException("TEST", "AbortError"));
      });
    });
    return Promise.race([ready, stopped]);
  });
});

afterEach(() => {
  cleanup();
  act(endPageLock);
  takeReturnPath(RETURN_PATHS);
});

async function show(language: Language = "en") {
  await client.query(meQuery);
  const router = createMemoryRouter(
    [
      { path: "/settings/keys", element: <KeysPage /> },
      { path: "*", element: null },
    ],
    { initialEntries: ["/settings/keys"] },
  );
  await renderWithText(
    <QueryClientProvider client={client}>
      <LiveRegions>
        <RouterProvider router={router} useTransitions={false} />
      </LiveRegions>
    </QueryClientProvider>,
    language,
  );
  return router;
}

function rows(): Promise<HTMLElement[]> {
  return screen
    .findByRole("list", { name: "Keys" })
    .then((list) => within(list).getAllByRole("listitem"));
}

function details(): HTMLElement {
  return screen.getByRole("region", { name: "Key" });
}

function press(name: string | RegExp): void {
  fireEvent.click(screen.getByRole("button", { name }));
}

function nameField(): HTMLElement {
  return screen.getByRole("textbox", { name: /^Name/ });
}

function type(value: string): void {
  fireEvent.change(nameField(), { target: { value } });
}

describe("an open vault", () => {
  it("shows both keys and the details of the first one", async () => {
    await show();
    const [code, key] = await rows();
    expect(code?.textContent).toContain("Vault codeTEST drawer");
    expect(code?.textContent).toContain("Last use 01.04.1970");
    expect(code?.textContent).toContain("Tested");
    expect(key?.textContent).toContain("Recovery key no. 3");
    expect(key?.textContent).toContain("Made on 10.01.1970");
    expect(screen.getByText("2 keys open your vault now")).toBeTruthy();
    expect(details().textContent).toContain("TEST drawer");
    expect(details().textContent).toContain("The app cannot show this code.");

    press(/^Recovery key/);
    expect(details().textContent).toContain("No name yet");
    expect(details().textContent).toContain("The app cannot show this key.");
    expect(document.activeElement?.textContent).toBe("Key");
  });

  it("takes a missing number for 1", async () => {
    vault(CODE, { ...KEY, keyNumber: undefined });
    await show();
    expect((await rows())[1]?.textContent).toContain("Recovery key no. 1");
  });

  it("offers a new name when the old one cannot be read", async () => {
    vault(CODE, { ...KEY, keyNumber: undefined, contentDamaged: true });
    await show();
    const key = (await rows())[1];
    expect(key?.textContent).toContain("The name cannot be read.");
    expect(key?.textContent).not.toContain("no.");
    press("Give it a name: Recovery key");
    expect(document.activeElement).toBe(nameField());
    expect(details().textContent).toContain("Recovery key");
    expect(details().textContent).not.toContain("no. 1");
  });

  it("offers no new name when the operator can perhaps save the old one", async () => {
    vault(CODE, { ...KEY, keyNumber: undefined, oldKeyMissing: true });
    await show();
    const key = (await rows())[1];
    expect(key?.textContent).toContain("The name cannot be read now.");
    expect(key?.textContent).not.toContain("no. 1");
    press(/^Recovery key/);
    expect(details().textContent).toContain("Contact the operator.");
    expect(screen.queryByRole("button", { name: /name/i })).toBeNull();
  });

  it.each(["UNTESTED", "ENROLLED"])("a new code in %s", async (state) => {
    const next = { ...CODE, id: "TEST-new", state, lastUsedAt: undefined };
    vault(CODE, next, KEY);
    await show();
    expect((await rows())[1]?.textContent).toContain("Not finished");
    expect(screen.getByText("2 keys open your vault now")).toBeTruthy();
    expect(document.body.textContent).toContain(
      "Your new vault code is not finished. Only the old code opens your vault.",
    );
  });

  it("a new recovery key that is not finished", async () => {
    vault(CODE, KEY, { ...KEY, id: "TEST-new", state: "ENROLLED" });
    await show();
    await rows();
    expect(document.body.textContent).toContain(
      "Your new recovery key is not finished. Of your recovery keys, only the old one opens your vault.",
    );
  });

  it("says nothing about an old key when there is none", async () => {
    vault(CODE, { ...KEY, state: "ENROLLED" });
    await show();
    expect((await rows())[1]?.textContent).toContain("Not finished");
    expect(screen.queryByText(/is not finished/)).toBeNull();
    expect(screen.getByText("1 key opens your vault now")).toBeTruthy();
  });

  it("with only one key", async () => {
    vault(CODE);
    await show();
    expect(await rows()).toHaveLength(1);
    expect(screen.getByText("1 key opens your vault now")).toBeTruthy();
  });

  it("says that the keys cannot be shown, and tries again", async () => {
    answers["GET /api/vault"] = refusal("internal_error", 500);
    await show();
    expect(await screen.findByText("The keys cannot be shown.")).toBeTruthy();
    vault(CODE, KEY);
    press("Try again");
    expect(await rows()).toHaveLength(2);
  });

  it("keeps the list after a later read that failed, and says it", async () => {
    await show();
    await rows();
    answers["GET /api/vault"] = refusal("internal_error", 500);
    await act(() => client.invalidateQueries());
    const notice = "The keys could not be read again.";
    expect(await screen.findByText(notice)).toBeTruthy();
    expect(await rows()).toHaveLength(2);
    // The second failure changes nothing on the page, so it is said again.
    const spoken = screen.getByRole("alert");
    expect(spoken.children).toHaveLength(1);
    press("Try again");
    await waitFor(() => {
      expect(spoken.children).toHaveLength(2);
    });
    vault(CODE);
    press("Try again");
    await waitFor(() => {
      expect(screen.queryByText(notice)).toBeNull();
    });
    expect(await rows()).toHaveLength(1);
    expect(document.activeElement?.textContent).toBe("Keys");
  });
});

describe("the name", () => {
  async function openForm(): Promise<void> {
    await show();
    await rows();
    press("Change the name");
    expect(document.activeElement).toBe(nameField());
  }

  it("is saved and shown in the list", async () => {
    answers[RENAME] = { ...CODE, label: "TEST box" };
    await openForm();
    type(" TEST box ");
    press("Save");
    await waitFor(() => {
      expect(screen.queryByRole("textbox")).toBeNull();
    });
    expect(sent).toEqual([[RENAME, { label: "TEST box" }]]);
    expect((await rows())[0]?.textContent).toContain("TEST box");
    expect(document.activeElement?.textContent).toBe("Change the name");
    expect(await screen.findByText("The name is saved.")).toBeTruthy();
  });

  it("stays in the field after an error of the service", async () => {
    answers[RENAME] = refusal("internal_error", 500);
    await openForm();
    type("TEST box");
    press("Save");
    await waitFor(() => {
      expect(details().textContent).toContain("Something went wrong.");
    });
    expect(nameField()).toHaveProperty("value", "TEST box");
    expect(details().textContent).toContain("TEST drawer");
  });

  it("stays after a lost answer, and can be saved again", async () => {
    await openForm();
    type("TEST box");
    press("Save");
    await waitFor(() => {
      expect(details().textContent).toContain("The server cannot be reached.");
    });
    expect(nameField()).toHaveProperty("value", "TEST box");
    answers[RENAME] = { ...CODE, label: "TEST box" };
    press("Save");
    await waitFor(() => {
      expect(screen.queryByRole("textbox")).toBeNull();
    });
    expect(sent).toHaveLength(2);
    expect(details().textContent).toContain("TEST box");
  });

  it("stays new when a read that began before the save ends after it", async () => {
    answers[RENAME] = { ...CODE, label: "TEST box" };
    await openForm();
    const { promise, resolve } = Promise.withResolvers<object>();
    answers["GET /api/vault"] = promise;
    act(() => {
      void client.invalidateQueries();
    });
    type("TEST box");
    press("Save");
    await waitFor(() => {
      expect(screen.queryByRole("textbox")).toBeNull();
    });
    await act(async () => {
      resolve({ state: "ACTIVE", methods: [CODE, KEY] });
      await new Promise((done) => setTimeout(done));
    });
    expect((await rows())[0]?.textContent).toContain("TEST box");
  });

  it("reads the list again after a save when the list was old", async () => {
    answers[RENAME] = { ...CODE, label: "TEST box" };
    await openForm();
    answers["GET /api/vault"] = refusal("internal_error", 500);
    await act(() => client.invalidateQueries());
    const notice = "The keys could not be read again.";
    expect(await screen.findByText(notice)).toBeTruthy();
    vault({ ...CODE, label: "TEST box" });
    type("TEST box");
    press("Save");
    await waitFor(async () => {
      expect(await rows()).toHaveLength(1);
    });
    expect(screen.queryByText(notice)).toBeNull();
  });

  it("stays in the field when the server is silent for 10 seconds", async () => {
    await openForm();
    answers[RENAME] = new Promise(() => undefined);
    type("TEST box");
    vi.useFakeTimers();
    try {
      press("Save");
      await act(() => vi.advanceTimersByTimeAsync(9_000));
      expect(details().textContent).toContain("Saving...");
      await act(() => vi.advanceTimersByTimeAsync(1_000));
    } finally {
      vi.useRealTimers();
    }
    expect(details().textContent).toContain("The server cannot be reached.");
    expect(nameField()).toHaveProperty("value", "TEST box");
  });

  it("must not be empty", async () => {
    await openForm();
    type("  ");
    press("Save");
    expect(sent).toEqual([]);
    expect(nameField().getAttribute("aria-invalid")).toBe("true");
  });

  it("of another person is shown, and the typed one stays", async () => {
    await openForm();
    type("TEST box");
    vault({ ...CODE, label: "TEST shelf" }, KEY);
    await act(() => client.invalidateQueries());
    await waitFor(() => {
      expect(details().textContent).toContain("TEST shelf");
    });
    expect(nameField()).toHaveProperty("value", "TEST box");
  });

  it("asks before another key takes its place", async () => {
    await openForm();
    type("TEST box");
    press(/^Recovery key/);
    const question = await screen.findByRole("dialog");
    fireEvent.click(
      within(question).getByRole("button", { name: "Stay here" }),
    );
    await waitFor(() => {
      expect(nameField()).toHaveProperty("value", "TEST box");
    });
    expect(details().textContent).toContain("Vault code");
  });

  it("goes away after the question", async () => {
    await openForm();
    type("TEST box");
    press(/^Recovery key/);
    const question = await screen.findByRole("dialog");
    fireEvent.click(within(question).getByRole("button", { name: "Leave" }));
    await waitFor(() => {
      expect(screen.queryByRole("textbox")).toBeNull();
    });
    expect(details().textContent).toContain("Recovery key no. 3");
    expect(sent).toEqual([]);
  });

  it("stays when a new list does not have its key", async () => {
    await openForm();
    type("TEST box");
    vault(KEY);
    await act(() => client.invalidateQueries());
    await waitFor(async () => {
      expect(await rows()).toHaveLength(1);
    });
    expect(nameField()).toHaveProperty("value", "TEST box");
    expect(details().textContent).toContain("Vault code");
  });

  it("gets the focus again from the row of a name that cannot be read", async () => {
    vault(CODE, { ...KEY, keyNumber: undefined, contentDamaged: true });
    await show();
    await rows();
    const button = "Give it a name: Recovery key";
    press(button);
    type("TEST box");
    screen.getByRole("button", { name: button }).focus();
    press(button);
    expect(document.activeElement).toBe(nameField());
    expect(nameField()).toHaveProperty("value", "TEST box");
  });

  it("goes away at a lock, with all other names", async () => {
    await openForm();
    type("TEST box");
    // The service has not answered yet that the vault is locked.
    act(() => {
      lockPage(client, "OTHER_TAB");
    });
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(document.body.textContent).not.toMatch(/TEST (?:box|drawer)/);

    const { label, ...code } = CODE;
    expect(label).not.toBe("");
    vault(code, { ...KEY, keyNumber: undefined });
    user("LOCKED");
    await act(() => client.query({ ...meQuery, staleTime: 0 }));
    expect(await screen.findByText(LOCKED_TEXT)).toBeTruthy();
    expect(document.body.textContent).not.toMatch(/TEST (?:box|drawer)/);
  });
});

/** The list of the locked vault, with the kinds and without the names. */
function lockedVault(): void {
  const { label, ...code } = CODE;
  expect(label).toBe("TEST drawer");
  vault(code, { ...KEY, keyNumber: undefined });
  user("LOCKED");
}

it("a tab that hears of the lock from /api/me before a poll reads the list again", async () => {
  await show();
  await rows();
  lockedVault();
  // The poll gets no answer.
  answers["GET /api/changes"] = new Promise(() => undefined);
  const stop = watchServer(client);
  await client.query({ ...meQuery, staleTime: 0 });
  await screen.findByText(LOCKED_TEXT);
  expect(document.body.textContent).not.toContain("TEST drawer");
  act(stop);
});

it("after a poll that says LOCKED, the list is read again without names", async () => {
  const memory = () =>
    JSON.stringify(
      client
        .getQueryCache()
        .getAll()
        .map(({ state }) => state.data),
    );
  await show();
  await rows();
  expect(memory()).toContain("TEST drawer");

  lockedVault();
  answers["GET /api/changes"] = {
    cursor: "TEST-1",
    reset: true,
    appState: "LOCKED",
    items: [],
  };
  const stop = watchServer(client);
  await screen.findByText(LOCKED_TEXT);
  expect(document.body.textContent).not.toContain("TEST drawer");
  expect(memory()).not.toContain("TEST drawer");
  act(stop);
});

describe("a locked vault", () => {
  beforeEach(() => {
    user("LOCKED");
    const { label, ...code } = CODE;
    expect(label).not.toBe("");
    vault(code, { ...KEY, keyNumber: undefined });
  });

  it("shows kinds and states, but no name and no number", async () => {
    await show();
    const [code, key] = await rows();
    expect(code?.textContent).toBe("Vault codeMade on 10.01.1970Tested");
    expect(key?.textContent).toBe("Recovery keyMade on 10.01.1970Tested");
    expect(screen.queryByRole("region", { name: "Key" })).toBeNull();
    expect(screen.queryByText(/open your vault now/)).toBeNull();
  });

  it("comes back to this page after the unlock", async () => {
    const router = await show();
    await rows();
    press("Unlock");
    expect(router.state.location.pathname).toBe("/unlock");
    expect(takeReturnPath(RETURN_PATHS)).toBe("/settings/keys");
  });

  it("speaks German", async () => {
    await show("de");
    expect(
      await screen.findByText(
        "Entsperren Sie den Tresor, um Namen zu sehen und Schlüssel zu ändern.",
      ),
    ).toBeTruthy();
  });
});
