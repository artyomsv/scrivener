import { act, fireEvent, render, screen } from "@testing-library/react";
import { type ReactElement, type ReactNode, Suspense } from "react";
import { createRoot } from "react-dom/client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiFault } from "../../api/apiError";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { PanelBoundary } from "../../design/primitives/PanelBoundary";
import { LanguageProvider } from "../../i18n/LanguageProvider";
import { loadTexts, switchLanguage } from "../../i18n/switchLanguage";
import { watchConsole } from "../../test/watchConsole";
import { RootBoundary, RouteBoundary } from "./boundaries";
import { lazyPage } from "./missingFile";
import {
  ROOT_HANDLERS,
  setSupportFacts,
  type SupportFacts,
  useSupportFacts,
} from "./supportFacts";

vi.mock(import("../../i18n/switchLanguage"), async (importOriginal) => ({
  ...(await importOriginal()),
  loadTexts: vi.fn(() => Promise.resolve()),
}));

const REQUEST_ID = "00000000-0000-4000-8000-000000000000";
const onLoadAgain = vi.fn();
const onHome = vi.fn();
const onLock = vi.fn(() => Promise.resolve());

beforeEach(async () => {
  await switchLanguage("en");
  onLoadAgain.mockReset();
  onHome.mockReset();
  onLock.mockReset();
  onLock.mockResolvedValue(undefined);
  setSupportFacts({ pageId: "P06", version: "TEST-0.0.1" });
});

/** A part that works or not, as the test wants it. */
let fault: Error | null = null;
function Part(): ReactElement {
  if (fault !== null) throw fault;
  return <p>TEST part works</p>;
}

function inApp(part: ReactNode): ReactElement {
  return (
    <LanguageProvider>
      <LiveRegions>{part}</LiveRegions>
    </LanguageProvider>
  );
}

function show(part: ReactNode) {
  const { onCaughtError, onRecoverableError } = ROOT_HANDLERS;
  return render(inApp(part), { onCaughtError, onRecoverableError });
}

function press(name: string): void {
  fireEvent.click(screen.getByRole("button", { name }));
}

function rootOf(part: ReactNode): ReactElement {
  return (
    <RootBoundary onLoadAgain={onLoadAgain} onLock={onLock}>
      {part}
    </RootBoundary>
  );
}

function routeOf(part: ReactNode): ReactElement {
  return (
    <>
      <nav>TEST shell</nav>
      <RouteBoundary onLoadAgain={onLoadAgain} onHome={onHome}>
        {part}
      </RouteBoundary>
    </>
  );
}

/** Each place of the browser where a text can stay. */
function traces(): string {
  return [
    new XMLSerializer().serializeToString(document),
    document.title,
    window.location.href,
    JSON.stringify(window.history.state),
  ].join("\n");
}

describe("NFR-67: a planted error with a CANARY- text", () => {
  it.each([
    ["root", rootOf(<Part />)],
    ["route", routeOf(<Part />)],
    [
      "panel",
      <PanelBoundary>
        <Part />
      </PanelBoundary>,
    ],
  ])("leaves nothing in the console and the page: %s", (_level, part) => {
    const lines = watchConsole();
    fault = new Error("CANARY-1");
    fault.name = "CANARY-2";
    show(part);
    expect(screen.queryByText("TEST part works")).toBeNull();
    expect(screen.getByRole("heading").textContent).toMatch(
      /^(Something went wrong in this page|This (page|part) cannot be shown)\.$/,
    );
    expect(lines).toEqual([]);
    expect(traces()).not.toContain("CANARY");
  });

  it("would be in the console without our handlers", () => {
    const lines = watchConsole();
    fault = new Error("CANARY-1");
    render(inApp(rootOf(<Part />)));
    expect(lines.flat().map(String).join(" ")).toContain("CANARY-1");
  });

  it("without a boundary leaves nothing in the console too", async () => {
    const lines = watchConsole();
    fault = new Error("CANARY-1");
    const onUncaughtError = vi.fn(ROOT_HANDLERS.onUncaughtError);
    // Not in "act", which throws the error again.
    createRoot(document.createElement("div"), {
      ...ROOT_HANDLERS,
      onUncaughtError,
    }).render(<Part />);
    await vi.waitFor(() => {
      expect(onUncaughtError).toHaveBeenCalledOnce();
    });
    expect(lines).toEqual([]);
  });
});

describe("the memory for support", () => {
  function Reader(): ReactElement {
    return <pre>{JSON.stringify(useSupportFacts())}</pre>;
  }

  function seen(): SupportFacts {
    const { container, unmount } = render(<Reader />);
    const facts = JSON.parse(container.textContent) as SupportFacts;
    unmount();
    return facts;
  }

  it("keeps the class of the error and the page, and nothing else", () => {
    ROOT_HANDLERS.onRecoverableError(new TypeError("CANARY-1"));
    setSupportFacts({ pageId: "P05" });
    expect(seen()).toEqual({
      pageId: "P05",
      version: "TEST-0.0.1",
      lastError: { name: "TypeError", pageId: "P06" },
    });
    ROOT_HANDLERS.onUncaughtError("CANARY-2");
    expect(seen().lastError).toEqual({ name: "Error", pageId: "P05" });
  });
});

describe("X4 an error in the shell", () => {
  it("shows the facts for support", () => {
    const error = { status: 500, code: "CANARY-1", requestId: REQUEST_ID };
    fault = new ApiFault(error, "GET");
    show(rootOf(<Part />));
    const names = screen.getAllByRole("term", { hidden: true });
    const values = screen.getAllByRole("definition", { hidden: true });
    expect(names.map((name) => name.textContent)).toEqual([
      "Page",
      "Request",
      "Version",
      "Kind of error",
    ]);
    expect(values.map((value) => value.textContent)).toEqual([
      "P06",
      REQUEST_ID,
      "TEST-0.0.1",
      "ApiFault",
    ]);
  });

  it("loads the app again only after a click", () => {
    fault = new Error("TEST");
    show(rootOf(<Part />));
    expect(onLoadAgain).not.toHaveBeenCalled();
    press("Load again");
    expect(onLoadAgain).toHaveBeenCalledOnce();
  });

  it("locks, and says when that did not work", async () => {
    fault = new Error("TEST");
    show(rootOf(<Part />));
    onLock.mockRejectedValueOnce(new Error("CANARY-1"));
    press("Lock now");
    const notice = "Not sure if your vault is locked.";
    expect((await screen.findAllByText(notice)).length).toBeGreaterThan(0);
    await act(async () => {
      press("Lock now");
      await Promise.resolve();
    });
    expect(onLock).toHaveBeenCalledTimes(2);
    expect(screen.queryByText(notice, { selector: "strong" })).toBeNull();
  });
});

describe("X5 a file of the app is missing", () => {
  const Missing = lazyPage<object>(() =>
    Promise.reject(new TypeError("CANARY-file")),
  );

  it.each([
    ["root", rootOf],
    ["route", routeOf],
  ])("is shown by the %s, and does not load by itself", async (_level, of) => {
    const lines = watchConsole();
    show(
      of(
        <Suspense>
          <Missing />
        </Suspense>,
      ),
    );
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe(
      "A new version is available.",
    );
    expect(onLoadAgain).not.toHaveBeenCalled();
    press("Load again");
    press("Load again");
    expect(onLoadAgain).toHaveBeenCalledOnce();
    expect(lines).toEqual([]);
  });

  it("is shown when only the texts of the page are missing", async () => {
    fault = null;
    vi.mocked(loadTexts).mockRejectedValueOnce(new TypeError("CANARY-texts"));
    const Page = lazyPage(() => Promise.resolve({ default: Part }), ["setup"]);
    show(
      routeOf(
        <Suspense>
          <Page />
        </Suspense>,
      ),
    );
    await screen.findByRole("heading", { name: "A new version is available." });
    expect(loadTexts).toHaveBeenCalledWith(["setup"]);
    expect(screen.queryByText("TEST part works")).toBeNull();
    expect(traces()).not.toContain("CANARY");
  });

  it("a file that is there is shown", async () => {
    fault = null;
    const Page = lazyPage(() => Promise.resolve({ default: Part }));
    show(
      <Suspense>
        <Page />
      </Suspense>,
    );
    expect(await screen.findByText("TEST part works")).toBeDefined();
  });
});

describe("an error in one part", () => {
  it("of a page leaves the shell usable, and can be tried again", () => {
    fault = new Error("TEST");
    show(routeOf(<Part />));
    expect(screen.getByRole("navigation").textContent).toBe("TEST shell");
    press("Home");
    expect(onHome).toHaveBeenCalledOnce();
    fault = null;
    press("Try again");
    expect(screen.getByText("TEST part works")).toBeDefined();
  });

  it("of a panel leaves the other parts usable, and can be tried again", () => {
    const onPress = vi.fn();
    fault = new ApiFault(
      { status: 500, code: "internal_error", requestId: REQUEST_ID },
      "GET",
    );
    show(
      <>
        <PanelBoundary>
          <Part />
        </PanelBoundary>
        <button onClick={onPress}>TEST other</button>
      </>,
    );
    expect(screen.getByRole("heading").textContent).toBe(
      "This part cannot be shown.",
    );
    expect(screen.getByText(`Request ${REQUEST_ID}`)).toBeDefined();
    press("TEST other");
    expect(onPress).toHaveBeenCalledOnce();
    fault = null;
    press("Try again");
    expect(screen.getByText("TEST part works")).toBeDefined();
  });
});
