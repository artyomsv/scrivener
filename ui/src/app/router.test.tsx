import { QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  fireEvent,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { StrictMode } from "react";
import { createMemoryRouter } from "react-router";
import {
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  onTestFinished,
  vi,
} from "vitest";
import { apiFetch } from "../api/apiFetch";
import { clearAtLock } from "../api/openedData";
import { makeQueryClient } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { i18n } from "../i18n/i18n";
import { LANGUAGES } from "../i18n/language";
import { endPageLock } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { openPeriod } from "../session/openPeriod";
import {
  dropStartReason,
  keepReturnPath,
  readStartReason,
  takeReturnPath,
} from "../session/returnPath";
import { renderWithText } from "../test/renderWithText";
import { watchConsole } from "../test/watchConsole";
import { openPath } from "./browserPage";
import { RootBoundary } from "./errors/boundaries";
import type { Flags } from "./flags";
import { AppPages, jumpWith, makeRoutes } from "./router";
import { loadShell } from "./shell/loadShell";
import { publicConfigQuery } from "./startQueries";
import { registerStartReactions } from "./startReactions";
import { watchServer } from "./watchServer";

vi.mock("./browserPage", { spy: true });

const ID = "00000000-0000-4000-8000-00000000000a";
const DOCUMENT = `/documents/${ID}`;

/** P05 shows them in its upload panel. */
const LIMITS = {
  fileBytes: 50_000_000,
  filePages: 200,
  filesPerUpload: 100,
  idleSeconds: 1,
  parallelUploads: 3,
  totalSeconds: 1,
  warningSeconds: 1,
};

/** What each path answers: a whole answer, or its JSON. A missing path is a server without a connection. */
let answers: Record<string, object>;
/** The server gets a call of this path and never answers. */
let silent = "";
let calls: string[];
let lines: unknown[][];
const scrollTo = vi.fn();

function user(appState: string, ...roles: string[]): void {
  answers["/api/me"] = { appState, roles, version: "TEST-0.0.1" };
}

/** The server of these tests. */
function serve(path: string): Promise<Response> {
  calls.push(path);
  if (path === silent) return new Promise<Response>(() => undefined);
  const body = answers[path];
  if (body === undefined) return Promise.reject(new TypeError("TEST"));
  return Promise.resolve(body instanceof Response ? body : Response.json(body));
}

beforeEach(() => {
  takeReturnPath([]);
  dropStartReason();
  endPageLock();
  // P02 and P03 ask for the name of the app, and P05 for the limits.
  answers = {
    "/api/public-config": { appName: "TEST app", features: [], limits: LIMITS },
  };
  silent = "";
  calls = [];
  lines = watchConsole();
  scrollTo.mockReset();
  // jsdom loads no page.
  vi.mocked(openPath).mockReset().mockReturnValue(undefined);
  vi.stubGlobal("scrollTo", scrollTo);
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  vi.stubGlobal("fetch", serve);
});

async function open(
  path: string,
  flags: Flags = {},
  client = makeQueryClient(),
) {
  const router = createMemoryRouter(makeRoutes(flags), {
    initialEntries: [path],
  });
  await renderWithText(
    <StrictMode>
      <LiveRegions>
        <RootBoundary onLoadAgain={vi.fn()} onLock={() => Promise.resolve()}>
          <QueryClientProvider client={client}>
            <AppPages router={router} />
          </QueryClientProvider>
        </RootBoundary>
      </LiveRegions>
    </StrictMode>,
    "en",
  );
  return router;
}

function heading(name: string): Promise<HTMLElement> {
  return screen.findByRole("heading", { level: 1, name });
}

/** The heading of P03. The name of the page in the title is only "Unlock". */
const UNLOCK = "Unlock your vault";

// The first load of a file can take longer than a test waits for a heading.
beforeAll(async () => {
  await loadShell();
  await import("./account/account");
  await import("./documents/documents");
  await import("./settings/settings");
  await import("./setup/setup");
  await import("./unlock/unlock");
});

function appName(): string {
  return i18n._("app.name");
}

/** The heading of the welcome page is a sentence. */
const WELCOME = "page.welcome.sentence";

const NOT_FOUND = "This page does not exist.";

describe("the guard", () => {
  it.each([
    ["ANONYMOUS", "/documents", "/welcome", WELCOME],
    ["NO_VAULT", "/documents", "/setup", "Set up your vault"],
    ["LOCKED", "/documents", "/unlock", UNLOCK],
    ["OPEN", "/documents", "/documents", "Documents"],
    ["CLOSING", "/documents", "/settings/account", "Settings"],
  ])("in %s, %s shows %s", async (state, path, shown, name) => {
    user(state);
    const router = await open(path);
    // A name that is no key stays as it is.
    await heading(i18n._(name));
    expect(router.state.location.pathname).toBe(shown);
    // "Back" does not come to the page that sent the user away.
    expect(router.state.historyAction).toBe(shown === path ? "POP" : "REPLACE");
    expect(lines).toEqual([]);
  });

  it("shows no page before the first answer", async () => {
    vi.stubGlobal("fetch", () => new Promise(() => undefined));
    await open("/documents");
    await act(() => Promise.resolve());
    expect(screen.queryByRole("heading")).toBeNull();
    expect(screen.getByRole("main").textContent).toBe("");
  });

  it.each([
    ["/documents", "the user"],
    ["/setup", "the flags"],
  ])("%s says after 1 s that it waits for %s", async (path) => {
    vi.useFakeTimers();
    try {
      user("NO_VAULT");
      const known = answers["/api/me"];
      vi.stubGlobal("fetch", (asked: string) =>
        path === "/setup" && asked === "/api/me"
          ? Promise.resolve(Response.json(known))
          : new Promise(() => undefined),
      );
      await open(path);
      const main = screen.getByRole("main");
      await act(() => vi.advanceTimersByTimeAsync(700));
      expect(main.textContent).toBe("");
      await act(() => vi.advanceTimersByTimeAsync(400));
      within(main).getByRole("heading", { name: "The page is loading." });
      expect(document.title).toBe(`Loading - ${appName()}`);
      expect(screen.queryByText("This takes longer than normal.")).toBeNull();
      await act(() => vi.advanceTimersByTimeAsync(9000));
      within(main).getByText("This takes longer than normal.");
    } finally {
      vi.useRealTimers();
    }
  });

  it("an unknown state opens no page", async () => {
    user("TEST_UNKNOWN");
    await open("/documents");
    await heading("Something went wrong in this page.");
    expect(screen.queryByText("Documents")).toBeNull();
  });

  it("a page for everybody waits for no answer", async () => {
    vi.stubGlobal("fetch", () => new Promise(() => undefined));
    await open("/welcome");
    await heading(i18n._(WELCOME));
    expect(document.title).toBe(`Welcome - ${appName()}`);
  });

  it("a page for everybody that needs no facts asks nothing", async () => {
    await open("/privacy");
    await heading("Privacy");
    expect(calls).toEqual([]);
  });

  // Part 01, section 9, step 1. Else the person would make a vault and then get a fault.
  it("without WebCrypto, nobody can start the set-up", async () => {
    vi.stubGlobal("crypto", {});
    user("NO_VAULT");
    await open("/setup");
    await heading("This browser cannot open your vault.");
    expect(screen.queryByText("Set up your vault")).toBeNull();
    expect(
      screen.queryByRole("button", { name: "I have read this" }),
    ).toBeNull();
  });

  it("a missing role looks like an unknown path", async () => {
    user("OPEN", "operator");
    await open("/admin/corpus");
    await heading(NOT_FOUND);
    expect(document.title).toBe(`Page not found - ${appName()}`);
    expect(document.querySelectorAll("title")).toHaveLength(1);
  });

  it("without a connection, the app says it and tries again", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true, advanceTimeDelta: 100 });
    try {
      await open("/documents");
      await act(() => vi.advanceTimersByTimeAsync(4000));
      await heading("The app cannot reach the server.");
      user("OPEN");
      fireEvent.click(screen.getByRole("button", { name: "Try again" }));
      await heading("Documents");
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("the shell", () => {
  function navigation(): HTMLElement[] {
    return screen.queryAllByRole("navigation", { name: "Main" });
  }

  it("has no button that can go away before the first answer", async () => {
    const answer = Promise.withResolvers<Response>();
    vi.stubGlobal("fetch", (path: string) =>
      path === "/api/me"
        ? answer.promise
        : Promise.resolve(Response.json(answers[path])),
    );
    await open("/");
    const header = screen.getByRole("banner");
    expect(header.textContent).toBe(appName());
    expect(screen.queryAllByRole("button")).toEqual([]);
    expect(within(header).queryAllByRole("link")).toEqual([]);
    answer.resolve(Response.json({ appState: "ANONYMOUS", roles: [] }));
    await heading(i18n._(WELCOME));
    within(screen.getByRole("contentinfo")).getByRole("button", {
      name: "Deutsch",
    });
  });

  it.each(["/api/me", "/api/public-config"])(
    "keeps the language beside a start screen, also in the next try: %s",
    async (missing) => {
      vi.useFakeTimers({ shouldAdvanceTime: true, advanceTimeDelta: 100 });
      try {
        user("OPEN");
        answers["/api/public-config"] = { features: ["TEST-flag"] };
        Reflect.deleteProperty(answers, missing);
        await open("/search", { "TEST-flag": ["P08"] });
        await act(() => vi.advanceTimersByTimeAsync(4000));
        await heading("The app cannot reach the server.");
        const name = "Deutsch";
        const button = screen.getByRole("button", { name });
        silent = missing;
        fireEvent.click(screen.getByRole("button", { name: "Try again" }));
        await act(() => vi.advanceTimersByTimeAsync(100));
        expect(screen.getByRole("button", { name })).toBe(button);
      } finally {
        vi.useRealTimers();
      }
    },
  );

  it.each([
    [NOT_FOUND, { features: [] }],
    ["The app cannot reach the server.", undefined],
  ])(
    'has its buttons around "%s" for a known user without a login',
    async (name, config) => {
      vi.useFakeTimers({ shouldAdvanceTime: true, advanceTimeDelta: 100 });
      try {
        if (config === undefined) {
          Reflect.deleteProperty(answers, "/api/public-config");
        } else {
          answers["/api/public-config"] = config;
        }
        const client = makeQueryClient();
        client.setQueryData(READS["/api/me"], {
          appState: "ANONYMOUS",
          roles: [],
        });
        await open("/search", { "TEST-flag": ["P08"] }, client);
        await act(() => vi.advanceTimersByTimeAsync(4000));
        await heading(name);
        screen.getByRole("button", { name: "Deutsch" });
      } finally {
        vi.useRealTimers();
      }
    },
  );

  it("an old fault of a call that this page does not need brings no button", async () => {
    const client = makeQueryClient();
    Reflect.deleteProperty(answers, "/api/public-config");
    await expect(
      client.query({ ...publicConfigQuery, retry: false }),
    ).rejects.toThrow();
    const { queryKey } = publicConfigQuery;
    expect(client.getQueryState(queryKey)?.errorUpdateCount).toBe(1);
    silent = "/api/me";
    await open("/search", { "TEST-flag": ["P09"] }, client);
    expect(calls).toContain("/api/me");
    expect(screen.getByRole("banner").textContent).toBe(appName());
    expect(screen.queryAllByRole("button")).toEqual([]);
  });

  it("has its buttons around a page that is off", async () => {
    answers["/api/public-config"] = { features: [] };
    await open("/search", { "TEST-flag": ["P08"] });
    await heading(NOT_FOUND);
    screen.getByRole("button", { name: "Deutsch" });
  });

  it("comes with the user and stays at a change of the page", async () => {
    user("OPEN");
    // A page that asks nothing itself.
    const router = await open("/activity");
    const main = screen.getByRole("main");
    await heading("Activity");
    const [side] = navigation();
    expect(side?.querySelector("[aria-current]")?.textContent).toBe("Activity");
    await act(() => router.navigate("/years"));
    await heading("Years");
    expect(navigation()[0]).toBe(side);
    expect(screen.getByRole("main")).toBe(main);
    expect(side?.querySelector("[aria-current]")?.textContent).toBe("Years");
    expect(calls).toEqual(["/api/me"]);
  });

  it("is not around the pages for everybody and the error screens", async () => {
    await open("/privacy");
    await heading("Privacy");
    expect(navigation()).toEqual([]);
  });

  it("is not around the privacy page while the account is deleted", async () => {
    user("CLOSING");
    const router = await open("/settings/account");
    await heading("Settings");
    await act(() => router.navigate("/privacy"));
    await heading("Privacy");
    expect(router.state.location.pathname).toBe("/privacy");
    expect(navigation()).toEqual([]);
  });

  it("is around a refused page, but marks nothing", async () => {
    user("OPEN");
    await open("/admin/corpus");
    await heading(NOT_FOUND);
    expect(navigation()).toHaveLength(2);
    expect(
      document.querySelector("[aria-current], [href*='admin']"),
    ).toBeNull();
  });

  it("Lock now leaves the page, also when the service did not lock", async () => {
    user("OPEN");
    const router = await open(DOCUMENT);
    await heading("Document");
    const [button] = screen.getAllByRole("button", { name: "Lock now" });
    if (button !== undefined) fireEvent.click(button);
    // At once, without a wait for the answer.
    expect(screen.queryByRole("heading", { name: "Document" })).toBeNull();
    await heading(UNLOCK);
    expect(router.state.location.pathname).toBe("/unlock");
    await screen.findByText(
      "This page is empty, but the server did not answer.",
    );
    // The big words come first for a reader, so they must be true too.
    const banner = within(screen.getByRole("banner"));
    banner.getByText("Not sure if locked");
    banner.getByText("Not sure");
    within(screen.getByRole("main")).getByText("Not sure if locked");
    expect(document.body.textContent).not.toContain("Vault locked");
    expect(document.body.textContent).not.toContain("You locked your vault.");
    // The service still says "OPEN", and no page of the vault comes back.
    await act(() => router.navigate("/years"));
    await heading(UNLOCK);

    answers["/api/vault/lock"] = {};
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    await waitFor(() => {
      expect(screen.getByRole("main").textContent).not.toContain(
        "the server did not answer",
      );
    });
    expect(calls.filter((path) => path === "/api/vault/lock")).toHaveLength(2);
    await banner.findByText("Vault locked");
    const main = within(screen.getByRole("main"));
    main.getByText("Locked");
    main.getByText("You locked your vault.");
    expect(document.body.textContent).not.toContain("Not sure");
  });

  it("Lock now says that it is locking until the service answers", async () => {
    user("OPEN");
    await open(DOCUMENT);
    await heading("Document");
    // Only the lock call waits. The page still reads the name of the app.
    silent = "/api/vault/lock";
    const [button] = screen.getAllByRole("button", { name: "Lock now" });
    if (button !== undefined) fireEvent.click(button);
    await heading(UNLOCK);
    within(screen.getByRole("banner")).getByText("Locking the vault");
    const main = within(screen.getByRole("main"));
    main.getByText("Locking");
    main.getByText("The server is locking your vault.");
    expect(document.body.textContent).not.toContain("Vault locked");
    expect(document.body.textContent).not.toContain("You locked your vault.");
    // Also not for a moment: a screen reader has read it then, and its region still has the text.
    expect(document.body.textContent).not.toContain("Not sure");
  });

  it("a lock that the service tells is never in doubt", async () => {
    user("OPEN");
    const client = makeQueryClient();
    await open(DOCUMENT, {}, client);
    await heading("Document");
    // Each text that was there, also for a moment.
    const seen: (string | null)[] = [];
    const watch = new MutationObserver(() => {
      seen.push(document.body.textContent);
    });
    watch.observe(document.body, {
      characterData: true,
      childList: true,
      subtree: true,
    });
    // As the service: the first answer of a loop says that all data is old.
    const poll = { cursor: "TEST-1", reset: true, items: [] };
    answers["/api/changes"] = { ...poll, appState: "LOCKED" };
    const stop = watchServer(client);
    user("LOCKED");
    await heading(UNLOCK);
    await within(screen.getByRole("banner")).findByText("Vault locked");
    await waitFor(() => {
      expect(calls.filter((path) => path === "/api/changes")).toHaveLength(2);
      expect(client.isFetching()).toBe(0);
    });
    act(stop);
    watch.disconnect();
    expect(seen.length).toBeGreaterThan(0);
    expect(seen.filter((text) => text?.includes("Not sure"))).toEqual([]);
  });

  it("a lock while the page loads stops no call of the unlock page", async () => {
    connectSession({ openPeriod });
    const answer = Promise.withResolvers<Response>();
    vi.stubGlobal("fetch", (path: string) =>
      path === "/api/me" ? answer.promise : serve(path),
    );
    const client = makeQueryClient();
    // With a flag, the frame asks for the configuration as soon as it knows the user.
    await open(DOCUMENT, { "TEST-flag": [] }, client);
    const known = Promise.withResolvers<undefined>();
    const stop = client.getQueryCache().subscribe(() => {
      if (client.getQueryData(READS["/api/me"]) === undefined) return;
      known.resolve(undefined);
    });
    await act(async () => {
      answer.resolve(
        Response.json({ appState: "OPEN", roles: [], version: "TEST-0.0.1" }),
      );
      await known.promise;
      // The answer is there, but the page has not drawn it. So the lock draws it.
      expect(calls).toEqual([]);
      lockPage(client, "OTHER_TAB");
      expect(calls).toEqual(["/api/public-config"]);
    });
    stop();
    await heading(UNLOCK);
  });

  it.each(["/api/me", "/api/public-config"])(
    "a lock while %s is under way asks for it again and shows the unlock page",
    async (slow) => {
      connectSession({ openPeriod });
      user("OPEN");
      const slowCalls: (AbortSignal | null | undefined)[] = [];
      let isSlow = true;
      vi.stubGlobal("fetch", (path: string, init: RequestInit) => {
        if (path !== slow) return serve(path);
        slowCalls.push(init.signal);
        return isSlow ? new Promise<Response>(() => undefined) : serve(path);
      });
      const client = makeQueryClient();
      await open(DOCUMENT, { "TEST-flag": [] }, client);
      await waitFor(() => {
        expect(slowCalls.length).toBeGreaterThan(0);
      });
      const before = slowCalls.length;
      isSlow = false;
      // Without "act", as in the browser.
      lockPage(client, "OTHER_TAB");
      expect(slowCalls[before - 1]?.aborted).toBe(true);
      await heading(UNLOCK);
      expect(slowCalls.length).toBeGreaterThan(before);
      expect(document.body.textContent).not.toContain("cannot be shown");
    },
  );

  it("the page is removed, also when a step of the lock fails", async () => {
    user("OPEN");
    const client = makeQueryClient();
    await open(DOCUMENT, {}, client);
    await heading("Document");
    onTestFinished(
      clearAtLock(() => {
        throw new TypeError("CANARY-1");
      }),
    );
    act(() => {
      lockPage(client, "OTHER_TAB");
    });
    expect(screen.queryByRole("heading", { name: "Document" })).toBeNull();
    await heading(UNLOCK);
    expect(lines).toEqual([]);
  });

  it("a tab that did not call says after a moment that nobody is sure", async () => {
    user("OPEN");
    const client = makeQueryClient();
    await open(DOCUMENT, {}, client);
    await heading("Document");
    act(() => {
      lockPage(client, "OTHER_TAB");
    });
    await heading(UNLOCK);
    const main = within(screen.getByRole("main"));
    main.getByText("Not sure if locked");
    // What a screen reader reads at once. The help of the lock button has the same words from the start.
    const said = screen.getByRole("alert", { hidden: true });
    expect(said.textContent).toBe("");
    await waitFor(
      () => {
        expect(said.textContent).toContain("Not sure if locked");
      },
      { timeout: 3000 },
    );
  });

  it("a lock of all devices that failed names no time", async () => {
    user("OPEN");
    await open(DOCUMENT);
    await heading("Document");
    fireEvent.click(screen.getByRole("button", { name: "Vault: Open" }));
    fireEvent.click(
      await screen.findByRole("menuitem", { name: "Lock everywhere" }),
    );
    const dialog = within(await screen.findByRole("dialog"));
    fireEvent.click(dialog.getByRole("button", { name: "Lock everywhere" }));
    await screen.findByText("Vaults can stay open, also on other devices.");
    expect(screen.getByRole("main").textContent).not.toMatch(/until/);
  });
});

describe("the logout", () => {
  it("is a page load, and the welcome page then says it", async () => {
    user("LOCKED");
    await open("/unlock");
    await heading(UNLOCK);
    expect(readStartReason()).toBeNull();
    const [link] = screen.getAllByRole("link", { name: "Log out" });
    if (link !== undefined) fireEvent.click(link);
    expect(vi.mocked(openPath).mock.calls).toEqual([["/api/auth/logout"]]);
    expect(readStartReason()).toBe("LOGGED_OUT");
  });

  it("empties the page and forgets the wanted page", async () => {
    user("OPEN");
    await open(DOCUMENT);
    await heading("Document");
    fireEvent.click(screen.getByRole("button", { name: "Vault: Open" }));
    fireEvent.click(await screen.findByRole("menuitem", { name: "Log out" }));
    expect(screen.queryByRole("heading", { name: "Document" })).toBeNull();
    expect(takeReturnPath([DOCUMENT])).toBeNull();
    expect(vi.mocked(openPath).mock.calls).toEqual([["/api/auth/logout"]]);
  });

  it("another page of the service gives no reason", async () => {
    user("ANONYMOUS");
    await open("/welcome");
    fireEvent.click(await screen.findByRole("link", { name: "Log in" }));
    expect(readStartReason()).toBeNull();
  });
});

describe("page not found", () => {
  it.each([
    "/CANARY-path",
    "/documents/CANARY-name",
    `/documents/${ID.toUpperCase()}`,
    "/documents/",
    "/Documents",
    "/%64ocuments",
    `/years/${ID}/CANARY-path`,
  ])("%s asks nothing and does not show the path", async (path) => {
    await open(path);
    await heading(NOT_FOUND);
    expect(document.documentElement.textContent).not.toContain("CANARY");
    expect(document.title).toBe(`Page not found - ${appName()}`);
    expect(calls).toEqual([]);
    expect(lines).toEqual([]);
    const links = within(screen.getByRole("main")).getAllByRole("link");
    expect(links.map((link) => link.getAttribute("href"))).toEqual([
      "/",
      "/documents",
    ]);
  });

  it("a page that is off", async () => {
    user("OPEN");
    answers["/api/public-config"] = { features: [] };
    await open("/search", { "TEST-flag": ["P08"] });
    await heading(NOT_FOUND);
  });

  it("the same page with its flag", async () => {
    user("OPEN");
    answers["/api/public-config"] = { features: ["TEST-flag"] };
    await open("/search", { "TEST-flag": ["P08"] });
    await heading("Search");
  });
});

describe("the return path", () => {
  it("keeps only the path before the login", async () => {
    user("ANONYMOUS");
    await open(`/documents/${ID}?text=CANARY-query#CANARY-fragment`);
    await heading(i18n._(WELCOME));
    // Nobody was logged in, so no login ended.
    expect(screen.queryByText("Your login ended.")).toBeNull();
    expect(takeReturnPath([DOCUMENT])).toBe(DOCUMENT);
  });

  it("is used once at the home page", async () => {
    user("OPEN");
    keepReturnPath(DOCUMENT, [DOCUMENT]);
    const router = await open("/");
    await heading("Document");
    expect(takeReturnPath([DOCUMENT])).toBeNull();
    await act(() => router.navigate("/"));
    await heading("Home");
  });

  it("waits for the unlock", async () => {
    user("LOCKED");
    keepReturnPath(DOCUMENT, [DOCUMENT]);
    const router = await open("/");
    await heading(UNLOCK);
    expect(router.state.location.pathname).toBe("/unlock");
    expect(takeReturnPath([DOCUMENT])).toBe(DOCUMENT);
  });

  it("is used after the unlock, and the field had the focus", async () => {
    user("LOCKED");
    const check = { id: ID, vaultId: ID };
    answers["/api/vault/checks"] = check;
    answers[`/api/vault/checks/${ID}/unlock-key`] = check;
    const router = await open(DOCUMENT);
    await heading(UNLOCK);
    const field = screen.getByLabelText("Vault code");
    await waitFor(() => {
      expect(document.activeElement).toBe(field);
    });
    user("OPEN");
    // V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
    fireEvent.input(field, {
      target: { value: "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Unlock" }));
    await heading("Document");
    expect(router.state.location.pathname).toBe(DOCUMENT);
  });

  it("also from the welcome page, for a user who is logged in", async () => {
    user("OPEN");
    keepReturnPath(DOCUMENT, [DOCUMENT]);
    const router = await open("/welcome");
    await heading("Document");
    expect(router.state.location.pathname).toBe(DOCUMENT);
    expect(takeReturnPath([DOCUMENT])).toBeNull();
  });

  it("from the welcome page, the guard decides again", async () => {
    user("NO_VAULT");
    keepReturnPath(DOCUMENT, [DOCUMENT]);
    const router = await open("/welcome");
    await heading("Set up your vault");
    expect(router.state.location.pathname).toBe("/setup");
  });

  it("is kept when the login ends, and the welcome page says why", async () => {
    user("OPEN");
    const router = await open(DOCUMENT);
    await heading("Document");
    act(() => {
      jumpWith(router, makeQueryClient())("/welcome");
    });
    const sentence = await heading(i18n._(WELCOME));
    expect(screen.getByText("Your login ended.")).toBeTruthy();
    await waitFor(() => {
      expect(document.activeElement).toBe(sentence);
    });
    expect(router.state.location.search).toBe("");
    expect(router.state.location.state).toBeNull();
    expect(takeReturnPath([DOCUMENT])).toBe(DOCUMENT);
    expect(readStartReason()).toBeNull();
  });

  it("ignores a foreign address", async () => {
    user("OPEN");
    const foreign = "//evil.test/documents";
    keepReturnPath(foreign, [foreign]);
    await open("/");
    await heading("Home");
    expect(takeReturnPath([foreign])).toBeNull();
  });

  it("is kept when the service locks the vault", async () => {
    user("OPEN");
    answers["/api/vault"] = new Response('{"code":"vault_locked"}', {
      status: 423,
      headers: { "Content-Type": "application/problem+json" },
    });
    const client = makeQueryClient();
    const router = await open(DOCUMENT, {}, client);
    await heading("Document");
    const end = registerStartReactions(client, jumpWith(router, client));
    const me = { queryKey: READS["/api/me"] };
    const answersOfMe = () =>
      client.getQueryState(me.queryKey)?.dataUpdateCount;
    await act(() =>
      expect(apiFetch("/api/vault", { userAction: false })).rejects.toThrow(),
    );
    end();
    await heading(UNLOCK);
    // The second answer still says "OPEN". It must not lead away from the unlock page.
    await waitFor(() => {
      expect(answersOfMe()).toBe(2);
    });
    await heading(UNLOCK);
    user("LOCKED");
    await act(() => client.invalidateQueries(me));
    expect(answersOfMe()).toBe(3);
    await heading(UNLOCK);
    expect(router.state.location.pathname).toBe("/unlock");
    expect(takeReturnPath([DOCUMENT])).toBe(DOCUMENT);
  });

  it.each([
    ["LOCKED", "/unlock", UNLOCK],
    ["OPEN", "/", "page.home.title"],
  ])("another tab has ended the set-up: %s", async (state, path, title) => {
    user("SETUP");
    answers["/api/vault"] = {
      methods: [],
      // The other tab ends the set-up after the first answer about the user.
      get state() {
        user(state);
        return "ACTIVE";
      },
    };
    const router = await open("/setup");
    await heading(i18n._(title));
    expect(router.state.location.pathname).toBe(path);
  });

  it("the set-up stays open when its vault is closed", async () => {
    user("SETUP");
    answers["/api/vault"] = { state: "SETUP", methods: [] };
    const router = await open("/setup");
    await heading("Set up your vault");
    act(() => {
      jumpWith(router, makeQueryClient())("/unlock");
    });
    expect(router.state.location.pathname).toBe("/setup");
  });
});

describe("a change of the page", () => {
  it("moves the focus to the heading and starts at the top", async () => {
    user("OPEN");
    const router = await open("/documents");
    const first = await heading("Documents");
    expect(document.activeElement).not.toBe(first);
    expect(scrollTo).not.toHaveBeenCalled();
    expect(document.title).toBe(`Documents - ${appName()}`);

    vi.stubGlobal("scrollY", 300);
    fireEvent.scroll(window);
    await act(() => router.navigate("/years"));
    const second = await heading("Years");
    expect(document.activeElement).toBe(second);
    expect(second.tabIndex).toBe(-1);
    expect(scrollTo).toHaveBeenLastCalledWith(0, 0);
    expect(document.title).toBe(`Years - ${appName()}`);
    expect(router.state.location.state).toBeNull();

    await act(() => router.navigate(-1));
    const back = await heading("Documents");
    await waitFor(() => {
      expect(document.activeElement).toBe(back);
    });
    expect(scrollTo).toHaveBeenLastCalledWith(0, 300);
  });

  it("a link does not load the app again", async () => {
    user("OPEN");
    const router = await open("/TEST-unknown");
    const page = within(screen.getByRole("main"));
    fireEvent.click(await page.findByRole("link", { name: "Documents" }));
    await heading("Documents");
    expect(router.state.location.pathname).toBe("/documents");
    expect(router.state.location.state).toBeNull();
  });
});

it.each(LANGUAGES)(
  "no page has a text without a key in %s",
  async (language) => {
    user("OPEN", "corpus-editor", "operator");
    const router = createMemoryRouter(makeRoutes(), { initialEntries: ["/"] });
    await renderWithText(
      <QueryClientProvider client={makeQueryClient()}>
        <LiveRegions>
          <AppPages router={router} />
        </LiveRegions>
      </QueryClientProvider>,
      language,
    );
    for (const path of ["/", "/years/compare", "/admin/operations", "/TEST"]) {
      await act(() => router.navigate(path));
      const { textContent } = await screen.findByRole("heading", { level: 1 });
      expect(textContent).not.toMatch(/^(page|screen|error)\./);
      expect(document.title).not.toMatch(/(page|screen|error)\./);
    }
  },
);
