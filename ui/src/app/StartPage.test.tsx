import { readFileSync } from "node:fs";
import path from "node:path";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  fireEvent,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { StrictMode } from "react";
import { MemoryRouter, Route, Routes } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { connectSession } from "../api/sessionPort";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { i18n } from "../i18n/i18n";
import { type Language, LANGUAGES } from "../i18n/language";
import {
  dropDeletionEnd,
  dropNewLogin,
  dropStartReason,
  keepDeletionEnd,
  keepNewLogin,
  keepStartReason,
  readDeletionEnd,
  readNewLogin,
  readStartReason,
  type StartReason,
} from "../session/returnPath";
import { startLeaving } from "../session/leaving";
import { renderWithText } from "../test/renderWithText";
import { watchConsole } from "../test/watchConsole";
import { readPreference, switchTheme } from "./preferences";
import { AppFrame } from "./shell/AppFrame";
import { WelcomeFooter } from "./shell/WelcomeFooter";
import { StartPage } from "./StartPage";
import { watchServer } from "./watchServer";

const DOWN = "The login service does not answer.";

/** What each path answers. Without an entry, the answer never comes. */
let answers: Record<string, () => Promise<Response>>;
let calls: string[];
let lines: unknown[][];

function user(appState: string): void {
  const me = { appState, roles: [], version: "TEST-0.0.1" };
  answers["/api/me"] = () => Promise.resolve(Response.json(me));
}

function refuse(code: string, status: number): void {
  answers["/api/me"] = () =>
    Promise.resolve(
      new Response(JSON.stringify({ code }), {
        status,
        headers: { "Content-Type": "application/problem+json" },
      }),
    );
}

beforeEach(() => {
  dropStartReason();
  dropNewLogin();
  dropDeletionEnd();
  switchTheme("system");
  answers = {};
  calls = [];
  lines = watchConsole();
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  vi.stubGlobal("fetch", (address: string) => {
    calls.push(address);
    return answers[address]?.() ?? new Promise(() => undefined);
  });
});

function makeClient(): QueryClient {
  return new QueryClient({ defaultOptions: { queries: { retry: false } } });
}

async function open(
  language: Language = "en",
  client = makeClient(),
): Promise<HTMLElement> {
  const { container } = await renderWithText(
    <StrictMode>
      <LiveRegions>
        <QueryClientProvider client={client}>
          <MemoryRouter initialEntries={["/welcome"]}>
            <Routes>
              <Route
                path="/welcome"
                element={
                  <AppFrame kind="welcome" footer={<WelcomeFooter />}>
                    <StartPage />
                  </AppFrame>
                }
              />
              <Route path="/" element={<p>TEST home</p>} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </LiveRegions>
    </StrictMode>,
    language,
  );
  return container;
}

/** After all answers that are on their way. */
async function settle(): Promise<void> {
  await act(() => new Promise((resolve) => setTimeout(resolve, 20)));
}

function logIn(): HTMLElement {
  return screen.getByRole("link", { name: i18n._("action.log_in") });
}

function heading(): HTMLElement {
  return screen.getByRole("heading", { level: 1 });
}

describe.each(LANGUAGES)("in %s", (language) => {
  it("shows its parts in the order of the specification", async () => {
    answers["/api/public-config"] = () =>
      Promise.resolve(Response.json({ version: "TEST-0.0.1" }));
    const page = await open(language);
    await screen.findByText("Version TEST-0.0.1");
    const text = page.textContent;
    const places = [
      "page.welcome.sentence",
      "action.log_in",
      "page.welcome.account_note",
      "promise.copy",
      "promise.no_key",
      "promise.session",
      "language.en",
      "value.theme_light",
      "page.privacy.title",
    ].map((key) => {
      const words = i18n._(key);
      expect(words).not.toBe(key);
      return text.indexOf(words);
    });
    expect(places).not.toContain(-1);
    expect(places).toEqual(places.toSorted((a, b) => a - b));
    expect(heading().textContent).toBe(i18n._("page.welcome.sentence"));
    // The pages of Keycloak then have the language of the app and not the one of the browser.
    expect(logIn().getAttribute("href")).toBe(
      `/api/auth/login?ui_locales=${language}`,
    );
    expect(
      screen
        .getByRole("link", { name: i18n._("page.privacy.title") })
        .getAttribute("href"),
    ).toBe("/privacy");
    expect(lines).toEqual([]);
  });
});

describe("the promises", () => {
  const DOCS = path.resolve(import.meta.dirname, "../../../docs");

  function read(file: string): string {
    return readFileSync(path.join(DOCS, file), "utf8");
  }

  function shownPromises(): string[] {
    return screen
      .getAllByRole("listitem")
      .map((item) => item.querySelector("p")?.textContent ?? "");
  }

  it("are the first three true sentences of architecture.md, 4.2", async () => {
    const part =
      read("architecture.md").split("\n## 4.2 ")[1]?.split("\n## ")[0] ?? "";
    const sentences = [...part.matchAll(/^- \*\*True:\*\* "(.+)"$/gm)].map(
      (match) => match[1],
    );
    expect(sentences).toHaveLength(4);
    await open("en");
    // The fourth one is about the AI. It belongs to the question before a text is sent.
    expect(shownPromises()).toEqual(sentences.slice(0, 3));
  });

  it("are the German sentences of part 08, section 17", async () => {
    const part = read("spec/08-user-interface.md");
    const sentences = ["copy", "no_key", "session"].map((name) => {
      const row = part
        .split("\n")
        .find((line) => line.startsWith(`| \`promise.${name}\` |`));
      return row?.split(" | ")[2]?.replace(/ \|$/, "");
    });
    expect(sentences).not.toContain(undefined);
    await open("de");
    expect(shownPromises()).toEqual(sentences);
  });
});

describe("the login", () => {
  it("works before any answer is there", async () => {
    await open();
    expect(calls).toContain("/api/me");
    expect(logIn().getAttribute("href")).toBe("/api/auth/login?ui_locales=en");
    expect(screen.queryByText(/^Version/)).toBeNull();
  });

  it.each([
    ["network", 0],
    ["service_unavailable", 503],
    ["internal_error", 500],
  ])("works when GET /api/me fails with %s", async (code, status) => {
    if (status === 0) {
      answers["/api/me"] = () => Promise.reject(new TypeError("CANARY-error"));
    } else {
      refuse(code, status);
    }
    const page = await open();
    await settle();
    expect(logIn()).toBeTruthy();
    expect(screen.queryByText(DOWN)).toBeNull();
    expect(page.textContent).not.toContain("CANARY");
    expect(lines).toEqual([]);
  });

  it.each(["NO_VAULT", "SETUP", "LOCKED", "OPEN", "CLOSING"])(
    "is not needed in %s: the home page decides",
    async (state) => {
      user(state);
      await open();
      await screen.findByText("TEST home");
    },
  );
});

it("says to the page of the account that the new login did not work", async () => {
  user("LOCKED");
  keepNewLogin("ASKED");
  await open();
  await screen.findByText("TEST home");
  expect(readNewLogin()).toBe("AWAY");
});

it("keeps the wish for a new login while nobody is logged in", async () => {
  user("ANONYMOUS");
  keepNewLogin("ASKED");
  await open();
  await settle();
  expect(readNewLogin()).toBe("ASKED");
});

describe("the message", () => {
  it.each([
    ["LOGIN_ENDED", "Your login ended. Log in again."],
    ["LOGGED_OUT", "You are logged out."],
    ["ACCOUNT_DELETED", "Your account is deleted."],
  ] as const)("%s is shown once", async (reason, message) => {
    user("ANONYMOUS");
    keepStartReason(reason);
    const page = await open();
    await settle();
    // A screen reader reads it with the heading.
    const id = heading().getAttribute("aria-describedby") ?? "";
    expect(document.getElementById(id)?.textContent.trim()).toBe(message);
    expect(page.textContent).toContain(message);
    expect(readStartReason()).toBeNull();
    expect(logIn()).toBeTruthy();
  });

  it.each([
    ["LOGIN_ENDED", "UNKNOWN", "deletion_unknown"],
    [null, "UNKNOWN", "deletion_unknown"],
    ["LOGIN_ENDED", "RUNS", "account_deleted"],
    [null, "RUNS", "account_deleted"],
    ["ACCOUNT_DELETED", "UNKNOWN", "account_deleted"],
    ["LOGGED_OUT", "UNKNOWN", "logged_out"],
  ] as const)(
    "%s with a deletion that is %s shows %s once",
    async (reason, deletion, key) => {
      user("ANONYMOUS");
      if (reason !== null) keepStartReason(reason);
      keepDeletionEnd(deletion, "TEST-mark");
      await open();
      await screen.findByText(i18n._(`page.welcome.${key}`));
      expect(screen.queryByText("Your login ended.")).toBeNull();
      expect(readDeletionEnd()).toBeNull();
    },
  );

  it.each(LANGUAGES)(
    "says in %s how to find out if the account is gone",
    async (language) => {
      user("ANONYMOUS");
      keepStartReason("LOGIN_ENDED");
      keepDeletionEnd("UNKNOWN", "TEST-mark");
      const page = await open(language);
      await settle();
      expect(page.textContent).toContain(
        language === "en"
          ? "If this does not work with the right password, your account is probably deleted."
          : "Geht das mit dem richtigen Passwort nicht, ist Ihr Konto wahrscheinlich gelöscht.",
      );
    },
  );

  it("leaves no reason behind when the person logs in on a page that is being left", async () => {
    const client = makeClient();
    startLeaving(client);
    user("ANONYMOUS");
    keepStartReason("LOGIN_ENDED");
    await open("en", client);
    await settle();
    expect(readStartReason()).toBe("LOGIN_ENDED");
    window.addEventListener(
      "click",
      (event) => {
        event.preventDefault();
      },
      { once: true },
    );
    fireEvent.click(logIn());
    expect(readStartReason()).toBeNull();
  });

  it("says nothing of a deletion to a person who is logged in", async () => {
    user("CLOSING");
    keepDeletionEnd("UNKNOWN", "TEST-mark");
    await open();
    await screen.findByText("TEST home");
  });

  it.each(["CANARY-reason", "logged_out", "", "LOGGED_OUT "])(
    "an unknown reason shows nothing: %j",
    async (reason) => {
      user("ANONYMOUS");
      keepStartReason(reason as StartReason);
      const page = await open();
      await settle();
      expect(heading().hasAttribute("aria-describedby")).toBe(false);
      expect(page.textContent).not.toContain("CANARY");
    },
  );

  it("does not say that a logout worked before the service says it", async () => {
    keepStartReason("LOGGED_OUT");
    await open();
    await settle();
    expect(screen.queryByText("You are logged out.")).toBeNull();
  });

  it("stays when the service still sees the login that ended", async () => {
    user("OPEN");
    keepStartReason("LOGIN_ENDED");
    await open();
    await settle();
    expect(screen.getByText("Your login ended.")).toBeTruthy();
    expect(screen.queryByText("TEST home")).toBeNull();
  });
});

it.each([
  ["LOGIN_ENDED", 0],
  [null, 1],
] as const)(
  "with the reason %s, a login that the service still sees starts %i polls",
  async (reason, polls) => {
    user("NO_VAULT");
    if (reason !== null) keepStartReason(reason);
    const client = makeClient();
    const stop = watchServer(client);
    await open("en", client);
    await settle();
    expect(calls).toContain("/api/me");
    expect(calls.filter((path) => path === "/api/changes")).toHaveLength(polls);
    stop();
  },
);

describe("the login service is down", () => {
  beforeEach(() => {
    refuse("login_service_unavailable", 503);
  });

  it("says it, and tries again", async () => {
    await open();
    const button = await screen.findByRole("button", { name: "Try again" });
    const notice = document.getElementById(
      heading().getAttribute("aria-describedby") ?? "",
    );
    expect(notice?.textContent.trim()).toBe(
      `${DOWN} Your documents are not affected.`,
    );
    expect(screen.getByRole("alert").textContent).toContain(DOWN);
    expect(screen.queryByRole("link", { name: "Log in" })).toBeNull();

    // It is still down.
    const before = calls.length;
    fireEvent.click(button);
    await settle();
    expect(calls.slice(before)).toEqual(["/api/me"]);
    expect(screen.getByRole("button", { name: "Try again" })).toBe(button);

    user("ANONYMOUS");
    fireEvent.click(button);
    await screen.findByRole("link", { name: "Log in" });
    expect(screen.queryByRole("button", { name: "Try again" })).toBeNull();
    expect(document.activeElement).toBe(heading());
    expect(lines).toEqual([]);
  });

  it.each(LANGUAGES)(
    "after a logout, it says in %s that the login there may be open",
    async (language) => {
      keepStartReason("LOGGED_OUT");
      const page = await open(language);
      const button = await screen.findByRole("button", {
        name: i18n._("action.try_again"),
      });
      const message = [
        i18n._("page.welcome.logged_out_here"),
        i18n._("page.welcome.login_still_open"),
      ].join(" ");
      const shown = () =>
        document
          .getElementById(heading().getAttribute("aria-describedby") ?? "")
          ?.textContent.trim();
      expect(message).not.toContain("page.welcome");
      expect(shown()).toBe(message);
      expect(screen.getByRole("alert").textContent).toContain(message);
      expect(page.textContent).not.toContain(
        i18n._("error.login_service_unavailable"),
      );

      // The service is back, but nobody has ended the login there.
      user("ANONYMOUS");
      fireEvent.click(button);
      await screen.findByRole("link", { name: i18n._("action.log_in") });
      expect(shown()).toBe(message);
      expect(document.activeElement).toBe(heading());
    },
  );

  it("says nothing about a logout after another reason", async () => {
    keepStartReason("ACCOUNT_DELETED");
    await open();
    await screen.findByRole("button", { name: "Try again" });
    expect(screen.queryByText("You are logged out of this app.")).toBeNull();
    expect(screen.queryAllByText(DOWN).length).toBeGreaterThan(0);
    // The account and its documents are gone.
    const notice = heading().getAttribute("aria-describedby") ?? "";
    expect(document.getElementById(notice)?.textContent.trim()).toBe(
      `Your account is deleted. ${DOWN}`,
    );
  });

  it("does not say that the documents are safe when the account can be gone", async () => {
    keepDeletionEnd("UNKNOWN", "TEST-mark");
    const page = await open();
    await screen.findByRole("button", { name: "Try again" });
    const notice = heading().getAttribute("aria-describedby") ?? "";
    expect(document.getElementById(notice)?.textContent.trim()).toBe(
      `Your account is possibly deleted. ${DOWN}`,
    );
    expect(page.textContent).not.toContain("are not affected");
  });

  it("keeps the message while the try runs", async () => {
    await open();
    const button = await screen.findByRole("button", { name: "Try again" });
    answers["/api/me"] = () => new Promise(() => undefined);
    fireEvent.click(button);
    await settle();
    expect(document.contains(button)).toBe(true);
    expect(heading().hasAttribute("aria-describedby")).toBe(true);
  });
});

describe("the footer", () => {
  it("stands beside the page and not in it", async () => {
    await open();
    const footer = screen.getByRole("contentinfo");
    expect(screen.getByRole("main").contains(footer)).toBe(false);
    expect(within(footer).getByRole("link", { name: "Privacy" })).toBeTruthy();
  });

  it("shows no version when the service has none", async () => {
    answers["/api/public-config"] = () =>
      Promise.resolve(Response.json({ version: "" }));
    await open();
    await settle();
    expect(screen.queryByText(/^Version/)).toBeNull();
  });

  it("changes the language without a reload, and keeps it", async () => {
    await open("en");
    fireEvent.click(screen.getByRole("button", { name: "Deutsch" }));
    await screen.findByRole("link", { name: "Anmelden" });
    expect(document.documentElement.lang).toBe("de");
    expect(readPreference("lang")).toBe("de");
    const pressed = screen.getByRole("button", { name: "Deutsch" });
    expect(pressed.getAttribute("aria-pressed")).toBe("true");
  });

  it("changes the theme, and keeps it", async () => {
    await open("en");
    const group = screen.getByRole("group", { name: "Theme" });
    const pressed = () => group.querySelector("[aria-pressed=true]");
    expect(pressed()?.textContent).toBe("System");
    fireEvent.click(screen.getByRole("button", { name: "Dark" }));
    await waitFor(() => {
      expect(pressed()?.textContent).toBe("Dark");
    });
    expect(document.documentElement.getAttribute("data-theme")).toBe("dark");
    expect(readPreference("theme")).toBe("dark");
  });
});
