import { act, fireEvent, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { startPolling } from "../../api/changes";
import { makeQueryClient } from "../../api/queryClient";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { renderWithText } from "../../test/renderWithText";
import { endPageLock, setLockedPage } from "../../session/lockedPage";
import { NOT_FOUND, PAGES } from "../pages";
import { AppFrame, type ShellFacts } from "./AppFrame";
import { frameOf } from "./frameOf";
import { NOTICE_ORDER, mostImportant } from "./shellNotice";
import * as parts from "./shellParts";
import { useShellNotices } from "./useShellNotices";

const TIMES = {
  minutesLeft: 12,
  idleEnd: new Date(1970, 0, 1, 14, 17).toISOString(),
  totalEnd: new Date(1970, 0, 1, 14, 46).toISOString(),
};

async function show(
  pageId: string,
  appState: string,
  { roles = [], ...more }: Partial<ShellFacts> & { roles?: string[] } = {},
) {
  const page = PAGES.find((each) => each.pageId === pageId) ?? NOT_FOUND;
  const shell: ShellFacts = {
    page,
    user: { appState, roles },
    features: [],
    flags: {},
    actions: {},
    ...more,
  };
  await renderWithText(
    <LiveRegions>
      <AppFrame kind={frameOf(page, appState)} shell={shell} parts={parts}>
        TEST
      </AppFrame>
    </LiveRegions>,
    "en",
  );
}

/** jsdom applies no CSS, so both navigations are there: the side and the bar of a phone. */
function navigations(): (string | null)[][] {
  return screen.getAllByRole("navigation", { name: "Main" }).map((navigation) =>
    within(navigation)
      .getAllByRole("link")
      .map((link) => link.textContent),
  );
}

describe("the navigation", () => {
  it("of an open vault", async () => {
    await show("P05", "OPEN", { roles: ["operator"] });
    expect(navigations()).toEqual([
      [
        "Search",
        "Home",
        "Documents",
        "Years",
        "Analyst",
        "Questions",
        "Sources",
        "Activity",
        "Settings",
        "Admin",
      ],
      ["Home", "Documents", "Years", "Analyst"],
    ]);
  });

  it.each([
    [
      "LOCKED",
      ["Sources", "Activity", "Settings", "Privacy", "Log out"],
      ["Sources", "Activity", "Settings", "Unlock"],
    ],
    [
      "NO_VAULT",
      ["Set up your vault", "Sources", "Activity", "Settings", "Privacy"],
      ["Set up your vault", "Sources", "Activity", "Settings"],
    ],
    [
      "CLOSING",
      ["Activity", "Settings", "Privacy", "Log out"],
      ["Activity", "Settings"],
    ],
  ])("in %s has only links that work", async (state, side, tabs) => {
    await show("P21", state);
    const [first = [], second] = navigations();
    expect(first.slice(0, side.length)).toEqual(side);
    expect(first.at(-1)).toBe("Log out");
    expect(second).toEqual(tabs);
  });

  it.each(["OPEN", "LOCKED"])(
    "has no admin link in %s without a role",
    async (state) => {
      await show("P22", state);
      fireEvent.click(screen.getByRole("button", { name: "More" }));
      expect(await screen.findByRole("menu")).toBeTruthy();
      expect(document.body.textContent).not.toContain("Admin");
      expect(document.querySelector('[href*="admin"]')).toBeNull();
    },
  );

  it("marks the current page, also for a page below it", async () => {
    await show("P06", "OPEN");
    const marked = document.querySelectorAll("[aria-current]");
    expect([...marked].map((link) => link.textContent)).toEqual([
      "Documents",
      "Documents",
    ]);
    expect(marked[0]?.getAttribute("aria-current")).toBe("page");
  });

  it("marks the button More for a page of its menu", async () => {
    await show("P22", "OPEN");
    const more = screen.getByRole("button", { name: "More" });
    expect(more.getAttribute("aria-current")).toBe("true");
  });

  it("marks nothing on a page that does not exist or that is refused", async () => {
    await show("P28", "OPEN");
    expect(document.querySelector("[aria-current]")).toBeNull();
  });

  it("shows a number only if there is one", async () => {
    await show("P05", "OPEN", { notes: { questions: "TEST 0 open" } });
    const link = screen.getByRole("link", { name: "Questions TEST 0 open" });
    expect(link.getAttribute("href")).toBe("/questions");
    expect(screen.getAllByRole("link", { name: "Documents" })).toHaveLength(2);
  });
});

describe("the state of the vault", () => {
  it("is only a word without the times", async () => {
    await show("P05", "OPEN");
    expect(screen.getByRole("banner").textContent).toContain("Vault open");
    expect(screen.getByRole("banner").textContent).not.toMatch(/\d/);
    expect(screen.queryByRole("button", { name: "Lock now" })).toBeNull();
    expect(screen.getByRole("button", { name: "Vault: Open" })).toBeTruthy();
  });

  it("promises no way to open it while the account is being deleted", async () => {
    await show("P27", "CLOSING");
    const banner = screen.getByRole("banner").textContent;
    expect(banner).toContain("no vault can be opened");
    expect(banner).not.toContain("The vault code opens it");
  });

  it("has the minutes and the buttons from outside", async () => {
    const lockNow = vi.fn();
    const stayOpen = vi.fn();
    await show("P05", "OPEN", {
      times: TIMES,
      actions: { lockNow, stayOpen },
    });
    const banner = within(screen.getByRole("banner"));
    banner.getByText("Locks in 12 minutes if you do nothing");
    // One in the box and one beside the chip.
    const buttons = banner.getAllByRole("button", { name: "Lock now" });
    expect(buttons).toHaveLength(2);
    for (const button of buttons) fireEvent.click(button);
    expect(lockNow).toHaveBeenCalledTimes(2);

    fireEvent.click(
      banner.getByRole("button", { name: "Vault: Open, 12 min" }),
    );
    const menu = await screen.findByRole("menu");
    expect(menu.textContent).toContain(
      "Locks at 14:17 without activity. Ends at 14:46 in any case.",
    );
    const entries = within(menu).getAllByRole("menuitem");
    expect(entries.map((entry) => entry.textContent)).toEqual([
      "Stay open",
      "Lock now",
      "Log out",
    ]);
    expect(entries[2]?.getAttribute("href")).toBe("/api/auth/logout");
    const [first] = entries;
    if (first !== undefined) fireEvent.click(first);
    expect(stayOpen).toHaveBeenCalledOnce();
  });

  it("offers more time in the last minutes, and at the total end only a new unlock", async () => {
    const unlockAgain = vi.fn();
    await show("P05", "OPEN", {
      times: { ...TIMES, minutesLeft: 1, idleEnd: TIMES.totalEnd },
      actions: { stayOpen: vi.fn(), unlockAgain },
    });
    screen.getByText("Locks in 1 minute in any case");
    expect(screen.queryByRole("button", { name: "Stay open" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Unlock again now" }));
    expect(unlockAgain).toHaveBeenCalledOnce();
  });

  it("an idle end 15 seconds before the total end cannot move, so the menu has the same words as at the total end", async () => {
    await show("P05", "OPEN", {
      times: {
        minutesLeft: 12,
        idleEnd: new Date(1970, 0, 1, 14, 45, 45).toISOString(),
        totalEnd: TIMES.totalEnd,
      },
      actions: { stayOpen: vi.fn(), unlockAgain: vi.fn() },
    });
    const banner = within(screen.getByRole("banner"));
    banner.getByText("Locks in 12 minutes in any case");
    fireEvent.click(
      banner.getByRole("button", { name: "Vault: Open, 12 min" }),
    );
    const menu = await screen.findByRole("menu");
    expect(menu.textContent).toContain("Ends at 14:45 in any case.");
    expect(menu.textContent).toContain("Unlock again now");
    expect(menu.textContent).not.toContain("Stay open");
  });

  it("locked leads to the unlock page, but not on that page", async () => {
    await show("P21", "LOCKED");
    const banner = within(screen.getByRole("banner"));
    banner.getByText("Vault locked");
    for (const name of ["Unlock", "Locked"]) {
      const link = banner.getByRole("link", { name });
      expect(link.getAttribute("href")).toBe("/unlock");
    }
  });

  it("the unlock page has only its own button", async () => {
    await show("P03", "LOCKED");
    const banner = within(screen.getByRole("banner"));
    banner.getByText("Vault locked");
    expect(banner.queryByRole("link", { name: "Unlock" })).toBeNull();
  });

  it("is not there without a vault", async () => {
    await show("P22", "NO_VAULT");
    expect(screen.getByRole("banner").textContent).not.toContain("Vault");
  });
});

describe("the notice bar", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("shows only the most important notice", async () => {
    const notices = NOTICE_ORDER.toReversed().map((kind) => ({
      kind,
      tone: "info" as const,
      title: `TEST ${kind}`,
    }));
    expect(mostImportant([])).toBeUndefined();
    expect(mostImportant(notices)?.kind).toBe("lock_failed");
    await show("P05", "OPEN", { notices });
    const text = screen.getByRole("main").textContent;
    expect(text).toContain("TEST lock_failed");
    expect(text).not.toContain("TEST no_connection");
  });

  // The picture of this state shows a fixed time, so it cannot find a wrong one. lockNow.test.ts has the sum.
  it("says until when the vault can stay open after a lock that failed", async () => {
    function Help() {
      return useShellNotices(vi.fn()).map(({ help }) => help);
    }
    setLockedPage({
      isLocked: true,
      call: {
        state: "FAILED",
        scope: "THIS",
        isSilent: true,
        openUntil: TIMES.idleEnd,
      },
    });
    const { container } = await renderWithText(<Help />, "en");
    expect(container.textContent).toBe("The vault can stay open until 14:17.");
    act(endPageLock);
    expect(container.textContent).toBe("");
  });

  it("does not call an error of the server a lost connection", async () => {
    vi.useFakeTimers();
    const { signal } = new AbortController();
    connectSession({ openPeriod: () => ({ number: 1, signal }) });
    vi.stubGlobal("fetch", () =>
      Promise.resolve(new Response(null, { status: 500 })),
    );
    const stop = startPolling(makeQueryClient(), vi.fn());
    // Three polls and their pauses.
    await vi.advanceTimersByTimeAsync(120_000);
    vi.useRealTimers();
    function Titles() {
      return useShellNotices(vi.fn()).map(({ title }) => title);
    }
    const { container } = await renderWithText(<Titles />, "en");
    expect(container.textContent).toBe("The app gets no new data now.");
    act(stop);
    expect(container.textContent).toBe("");
  });

  it("says when the connection is gone and when it is back", async () => {
    const online = vi.spyOn(navigator, "onLine", "get").mockReturnValue(true);
    function Titles() {
      return useShellNotices(vi.fn()).map(({ title }) => title);
    }
    const { container } = await renderWithText(<Titles />, "en");
    expect(container.textContent).toBe("");
    online.mockReturnValue(false);
    act(() => {
      window.dispatchEvent(new Event("offline"));
    });
    expect(container.textContent).toBe("No connection.");
    online.mockReturnValue(true);
    act(() => {
      window.dispatchEvent(new Event("online"));
    });
    expect(container.textContent).toBe("");
  });
});
