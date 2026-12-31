import {
  QueryClientProvider,
  type QueryClient,
  useQuery,
} from "@tanstack/react-query";
import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { type ReactElement, StrictMode } from "react";
import { afterEach, beforeAll, beforeEach, expect, it, vi } from "vitest";
import type { Me } from "../../api/generated";
import { makeQueryClient } from "../../api/queryClient";
import { makePageExit, PageExitContext } from "../../design/forms/pageExit";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { formatClock } from "../../i18n/format";
import type { Language } from "../../i18n/language";
import { noteServerTime } from "../../api/serverClock";
import { endPageLock, lockedPage } from "../../session/lockedPage";
import {
  LOST,
  press,
  PUT_KEY,
  service,
  startService,
  unlock,
  VAULT_CODE,
} from "../../test/fakeSetup";
import { isHeldByReact } from "../../test/heldByReact";
import { renderWithText } from "../../test/renderWithText";
import { meQuery } from "../startQueries";
import { holdActivity, watchActivity } from "../watchActivity";
import { watchVaultEnd } from "../watchVaultEnd";
import { LockWarning } from "./LockWarning";
import { useLockWarning } from "./useLockWarning";
import { useVaultTimes } from "./useVaultTimes";

const MINUTE = 60_000;
const ACTIVITY = "POST /api/vault/activity";
const IDLE = "Your vault locks soon";
const TOTAL = "Your session ends soon";
const LOGIN = "Your login ends soon";
const AGAIN = "Unlock again now";

let client: QueryClient;
let exit: ReturnType<typeof makePageExit>;
let stop: () => void;
/** What the browser would call for a real event. A script cannot make an event that is trusted. */
let hear: Map<string, (event: Event) => void>;
const lockNow = vi.fn();

function user(idleMinutes: number, totalMinutes = 60): Me {
  const at = (minutes: number) => new Date(minutes * MINUTE).toISOString();
  return {
    appState: "OPEN",
    roles: [],
    version: "TEST-0.0.1",
    idleEndsAt: at(idleMinutes),
    totalEndsAt: at(totalMinutes),
  };
}

function Page(): ReactElement {
  const { data } = useQuery({ ...meQuery, enabled: false });
  const times = useVaultTimes(data?.appState === "OPEN" ? data : undefined);
  const { actions, notices, dialog } = useLockWarning(
    times,
    lockNow,
    LockWarning,
  );
  return (
    <>
      <input aria-label="TEST input" />
      <button type="button" onClick={actions.stayOpen}>
        TEST stay
      </button>
      {actions.unlockAgain !== undefined && (
        <button type="button" onClick={actions.unlockAgain}>
          TEST again
        </button>
      )}
      {notices.map(({ kind, title }) => (
        <p key={kind}>{title}</p>
      ))}
      {dialog}
    </>
  );
}

async function open(me = user(15), language: Language = "en"): Promise<void> {
  // The form asks for the user again.
  service.answers["GET /api/me"] = me;
  client.setQueryData(meQuery.queryKey, me);
  await renderWithText(
    <StrictMode>
      <QueryClientProvider client={client}>
        <LiveRegions>
          <PageExitContext value={exit}>
            <Page />
          </PageExitContext>
        </LiveRegions>
      </QueryClientProvider>
    </StrictMode>,
    language,
  );
}

/** The page hears of new data with a timer. */
async function tell(me: object): Promise<void> {
  await act(() => {
    client.setQueryData(meQuery.queryKey, me as Me);
    return vi.advanceTimersByTimeAsync(0);
  });
}

async function goTo(minutes: number): Promise<void> {
  await act(() => vi.advanceTimersByTimeAsync(minutes * MINUTE - Date.now()));
}

function dialog(name = IDLE): HTMLElement | null {
  return screen.queryByRole("alertdialog", { name });
}

/** A real key: the listener of the window hears it before the dialog. */
async function key(name: string, repeat = false): Promise<void> {
  hear.get("keydown")?.({ isTrusted: true, repeat } as unknown as Event);
  fireEvent.keyDown(document.activeElement ?? document.body, {
    key: name,
    repeat,
  });
  await act(() => vi.advanceTimersByTimeAsync(0));
}

function activities(): number {
  return service.calls.filter(({ name }) => name === ACTIVITY).length;
}

function said(): string {
  return screen.getByRole("alert", { hidden: true }).textContent;
}

/** Nothing is read aloud for the next 40 seconds. */
async function expectSilence(from: number): Promise<void> {
  for (let step = 1; step <= 8; step += 1) {
    await goTo(from + step / 12);
    expect(said()).toBe("");
  }
}

beforeAll(async () => {
  // The first load of a file can take longer than a test waits.
  await import("../unlock/UnlockAgain");
});

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true, now: 0 });
  noteServerTime(new Date().toUTCString());
  startService();
  endPageLock();
  lockNow.mockReset();
  service.answers["GET /api/public-config"] = {
    appName: "TEST app",
    features: [],
    limits: { totalSeconds: 3600 },
  };
  client = makeQueryClient();
  exit = makePageExit();
  hear = new Map();
  const spy = vi
    .spyOn(window, "addEventListener")
    .mockImplementation(
      (name: string, listener: EventListenerOrEventListenerObject) => {
        if (typeof listener === "function") hear.set(name, listener);
      },
    );
  stop = watchActivity(client);
  // The parts of the page add their own listeners later.
  spy.mockRestore();
});

afterEach(() => {
  stop();
  vi.useRealTimers();
});

it("opens 2 minutes before the end and is read aloud again only at 1 minute", async () => {
  await open();
  await goTo(12.9);
  expect(dialog()).toBeNull();
  await goTo(13);
  expect(dialog()?.textContent).toContain(
    "in 2 minutes, because nothing was done.",
  );
  expect(document.activeElement?.textContent).toBe(IDLE);
  expect(said()).toBe("");
  await expectSilence(13);
  await goTo(14);
  expect(dialog()?.textContent).toContain("in 1 minute, because");
  expect(said()).toBe("Locks in 1 minute if you do nothing");
  // The words stay in the page for 7 seconds.
  await goTo(14.2);
  await expectSilence(14.2);
});

it.each([
  ["the idle end", user(15), 13, IDLE],
  ["the total end", user(60), 58, TOTAL],
])(
  "%s says it when the page has unsaved input",
  async (_name, me, at, title) => {
    await open(me);
    const forget = exit.hold(() => () => undefined);
    await goTo(at);
    const sentence = "Unsaved input on this page will be lost.";
    expect(dialog(title)?.textContent).toContain(sentence);
    await key("Escape");
    forget();
    await goTo(at + 1);
    expect(dialog(title)?.textContent).not.toContain(sentence);
  },
);

it("a key while it is open is no activity, also not the Escape that closes it", async () => {
  await open();
  await goTo(13);
  await key("a");
  await key("Escape");
  expect(dialog()).toBeNull();
  // The key is still down.
  await key("Escape", true);
  await goTo(13.8);
  expect(activities()).toBe(0);
  service.answers[ACTIVITY] = user(28);
  await key("a");
  expect(activities()).toBe(1);
  await goTo(14.5);
  expect(dialog()).toBeNull();
});

it("closed with Escape, it comes again at 1 minute, and then no more", async () => {
  await open();
  screen.getByLabelText("TEST input").focus();
  await goTo(13);
  await key("Escape");
  await waitFor(() => {
    expect(document.activeElement).toBe(screen.getByLabelText("TEST input"));
  });
  await goTo(13.9);
  expect(dialog()).toBeNull();
  await goTo(14);
  expect(dialog()).not.toBeNull();
  // It has just opened, so the screen reader reads all of it.
  expect(said()).toBe("");
  await key("Escape");
  await goTo(14.9);
  expect(dialog()).toBeNull();
  expect(activities()).toBe(0);
});

it("Stay open takes the new end and closes", async () => {
  await open();
  await goTo(13);
  service.answers[ACTIVITY] = user(28);
  press("Stay open");
  await waitFor(() => {
    expect(dialog()).toBeNull();
  });
  expect(activities()).toBe(1);
  await goTo(25.9);
  expect(dialog()).toBeNull();
  await goTo(26);
  expect(dialog()).not.toBeNull();
});

it.each([
  ["internal_error", "The server answered with an error."],
  [LOST, "The server did not answer."],
])(
  "Stay open that ends with %s: the warning stays and says it",
  async (answer, sentence) => {
    await open();
    await goTo(13);
    service.answers[ACTIVITY] = answer;
    press("Stay open");
    await screen.findByText(sentence);
    expect(dialog()).not.toBeNull();
    // It is read aloud one step after it is on the page.
    await waitFor(() => {
      expect(said()).toContain(sentence);
    });
    service.answers[ACTIVITY] = user(28);
    press("Stay open");
    await waitFor(() => {
      expect(dialog()).toBeNull();
    });
  },
);

it.each([
  ["the idle time from now", 60, 28],
  ["the total end", 20, 20],
])(
  "Stay open without an answer: the vault can stay open until %s",
  async (_name, totalMinutes, until) => {
    await open(user(15, totalMinutes));
    await goTo(13);
    service.answers[ACTIVITY] = LOST;
    press("Stay open");
    await screen.findByText("The server did not answer.");
    const time = formatClock(new Date(until * MINUTE).toISOString());
    expect(dialog()?.textContent).toContain(
      `the vault can stay open until ${time}.`,
    );
  },
);

it.each([
  [1, TOTAL, AGAIN],
  [15, TOTAL, AGAIN],
  [16, IDLE, "Stay open"],
])(
  "an idle end %i seconds before the total end",
  async (seconds, title, button) => {
    const idleEnd = new Date(60 * MINUTE - seconds * 1000).toISOString();
    await open({ ...user(60), idleEndsAt: idleEnd });
    await goTo(58.5);
    const text = dialog(title)?.textContent;
    expect(text).toContain(`at ${formatClock(idleEnd)}, in 2 minutes,`);
    expect(text).toContain(button);
    expect(text).not.toContain(button === AGAIN ? "Stay open" : AGAIN);
  },
);

it("Stay open that is refused because another tab has a new session: takes its end and shows no fault", async () => {
  await open();
  await goTo(13);
  service.answers[ACTIVITY] = "vault_locked";
  service.answers["GET /api/me"] = user(28);
  press("Stay open");
  await waitFor(() => {
    expect(dialog()).toBeNull();
  });
  expect(activities()).toBe(1);
  expect(screen.queryByText("The server answered with an error.")).toBeNull();
});

it("Stay open of the menu goes on when the warning opens in the meantime", async () => {
  await open();
  await goTo(12.95);
  const answer = Promise.withResolvers<Response>();
  service.answers[ACTIVITY] = answer.promise;
  press("TEST stay");
  await goTo(13);
  expect(dialog()).not.toBeNull();
  answer.resolve(Response.json(user(28)));
  await waitFor(() => {
    expect(dialog()).toBeNull();
  });
  expect(activities()).toBe(1);
});

it("Stay open without any answer: says it after 10 seconds", async () => {
  await open();
  await goTo(13);
  vi.stubGlobal("fetch", (_path: string, { signal }: RequestInit) => {
    const { promise, reject } = Promise.withResolvers<Response>();
    signal?.addEventListener("abort", () => {
      reject(new DOMException("TEST", "AbortError"));
    });
    return promise;
  });
  press("Stay open");
  await act(() => vi.advanceTimersByTimeAsync(9_000));
  expect(screen.queryByText("The server did not answer.")).toBeNull();
  await act(() => vi.advanceTimersByTimeAsync(1_500));
  await screen.findByText("The server did not answer.");
  expect(dialog()).not.toBeNull();
});

it("Stay open of the menu that fails: the page says it without the dialog", async () => {
  await open();
  service.answers[ACTIVITY] = LOST;
  press("TEST stay");
  await screen.findByText("The server did not answer.");
  expect(dialog()).toBeNull();
});

it("a later end from another tab closes it", async () => {
  await open();
  await goTo(13);
  expect(dialog()).not.toBeNull();
  await tell(user(27));
  expect(dialog()).toBeNull();
});

it("an answer that sets the clock back a little does not open it a second time", async () => {
  await open();
  await goTo(13);
  const before = dialog();
  noteServerTime(new Date(13 * MINUTE - 1_000).toUTCString());
  await tell({ ...user(15), roles: ["operator"] });
  expect(dialog()).toBe(before);
});

it("opens within a second after a sleep, in which the timers stood still", async () => {
  await open();
  // Not at a full minute: there the page looks again in any case.
  await goTo(12.2);
  vi.setSystemTime(13.5 * MINUTE);
  await act(() => vi.advanceTimersByTimeAsync(1_000));
  expect(dialog()?.textContent).toContain("in 2 minutes, because");
});

it("goes away when an answer says that the clock of the device was wrong", async () => {
  await open();
  await goTo(5);
  noteServerTime(new Date().toUTCString());
  vi.setSystemTime(14 * MINUTE);
  await act(() => vi.advanceTimersByTimeAsync(1_000));
  expect(dialog()).not.toBeNull();
  noteServerTime(new Date(5 * MINUTE).toUTCString());
  await act(() => vi.advanceTimersByTimeAsync(1_000));
  expect(dialog()).toBeNull();
  // The end is 15:00, and it opens at the right time.
  await act(() => vi.advanceTimersByTimeAsync(7.9 * MINUTE));
  expect(dialog()).toBeNull();
  await act(() => vi.advanceTimersByTimeAsync(0.1 * MINUTE));
  expect(dialog()).not.toBeNull();
});

it("is not there after the end: then nobody knows that the vault is open", async () => {
  await open();
  await goTo(14.9);
  expect(dialog()).not.toBeNull();
  await goTo(15);
  expect(dialog()).toBeNull();
});

it("at the total end only a new unlock helps, and the page keeps its input", async () => {
  const told = vi.fn();
  const otherTab = new BroadcastChannel("docvault");
  otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
    told(data);
  };
  await open(user(60));
  const input = screen.getByLabelText<HTMLInputElement>("TEST input");
  fireEvent.input(input, { target: { value: "TEST words" } });
  await goTo(58);
  expect(dialog(TOTAL)?.textContent).toContain(
    "A new unlock starts a new session.",
  );
  expect(screen.queryByRole("button", { name: "Stay open" })).toBeNull();
  press(AGAIN);
  await screen.findByLabelText("Vault code");
  expect(dialog("Unlock again")).not.toBeNull();
  service.answers["GET /api/me"] = user(73, 118);
  unlock();
  expect(isHeldByReact(input.parentElement ?? input, VAULT_CODE)).toBe(false);
  await waitFor(() => {
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });
  expect(service.calls.map(({ name }) => name)).toEqual([
    "POST /api/vault/checks",
    PUT_KEY,
  ]);
  expect(service.calls[0]?.body).toEqual({
    purpose: "UNLOCK",
    methodKind: "VAULT_CODE",
  });
  expect(input.isConnected).toBe(true);
  expect(input.value).toBe("TEST words");
  await waitFor(() => {
    expect(told.mock.calls).toEqual([[{ type: "opened" }]]);
  });
  otherTab.close();

  // The new session has its full time, so the next unlock can give more time too.
  await tell(user(118, 118));
  await goTo(116);
  expect(dialog(TOTAL)?.textContent).toContain(AGAIN);
  expect(screen.queryByText("TEST again")).not.toBeNull();
});

function atMinute(minute: number): string {
  return new Date(minute * MINUTE).toISOString();
}

function expectLoginEnd(warning: HTMLElement | null, end = 60): void {
  const time = formatClock(atMinute(end));
  expect(warning?.textContent).toContain(
    `Your vault locks at ${time}, in 2 minutes, because your login ends then. A new unlock gives no more time. After that, log in again.`,
  );
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  for (const name of [AGAIN, "Unlock", "Opening the vault...", "Stay open"]) {
    expect(screen.queryByRole("button", { name })).toBeNull();
  }
  expect(screen.queryByText("TEST again")).toBeNull();
}

it.each([0, 10])(
  "at the end of the login the first warning says it and offers no unlock (idle end %i seconds before)",
  async (seconds) => {
    const end = 60 - seconds / 60;
    // Only the answer of /api/me, as after a new load of the page and in each other tab.
    await open({ ...user(end), loginEndsAt: atMinute(60) });
    exit.hold(() => () => undefined);
    await goTo(58);
    const warning = dialog(LOGIN);
    expectLoginEnd(warning, end);
    expect(warning?.textContent).toContain(
      "Unsaved input on this page will be lost.",
    );
    press("Lock now");
    expect(lockNow).toHaveBeenCalledOnce();
  },
);

it.each([
  [15, LOGIN],
  [16, TOTAL],
])(
  "the login ends %i seconds after the total end: the warning is the one of %s",
  async (seconds, title) => {
    const loginEndsAt = new Date(60 * MINUTE + seconds * 1000).toISOString();
    await open({ ...user(60), loginEndsAt });
    await goTo(58);
    expect(dialog(title)).not.toBeNull();
    expect(screen.queryByRole("button", { name: AGAIN }) === null).toBe(
      title === LOGIN,
    );
  },
);

it("a later end of the login, from a fresh login in another tab, offers the unlock again", async () => {
  await open({ ...user(60), loginEndsAt: atMinute(60) });
  await goTo(58);
  expectLoginEnd(dialog(LOGIN));
  await tell({ ...user(60), loginEndsAt: atMinute(600) });
  expect(dialog(LOGIN)).toBeNull();
  expect(dialog(TOTAL)?.textContent).toContain(AGAIN);
});

it("an unlock whose new session ends at the same time: the form step ends", async () => {
  // A service of the release before does not tell the end of the login.
  await open(user(60));
  await goTo(58);
  press(AGAIN);
  const code = await screen.findByLabelText("Vault code");
  service.answers["GET /api/me"] = { ...user(60), loginEndsAt: atMinute(60) };
  act(() => {
    code.focus();
  });
  unlock();
  expectLoginEnd(await screen.findByRole("alertdialog", { name: LOGIN }));
  // The field that had the focus is gone. The next key must not meet a button.
  await waitFor(() => {
    expect(document.activeElement?.textContent).toBe(LOGIN);
  });
  expect(document.activeElement?.tagName).toBe("H2");
  expect(service.calls.map(({ name }) => name)).toContain(PUT_KEY);
});

it("a new session that the login makes shorter: the next warning is the one of the login", async () => {
  await open({ ...user(60), loginEndsAt: atMinute(88) });
  await goTo(58);
  press(AGAIN);
  await screen.findByLabelText("Vault code");
  const shorter = { ...user(73, 88), loginEndsAt: atMinute(88) };
  service.answers["GET /api/me"] = shorter;
  unlock();
  await waitFor(() => {
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });
  await tell({ ...user(88, 88), loginEndsAt: atMinute(88) });
  await goTo(86);
  expect(dialog(LOGIN)?.textContent).toContain(
    "A new unlock gives no more time.",
  );
});

it.each([
  ["without an answer", undefined],
  ["that is refused", "unlock_failed"],
])(
  "a new unlock %s made no new session: the page locks at the old end",
  async (_name, refusal) => {
    const stopActivity = stop;
    const stopEnd = watchVaultEnd(client);
    stop = () => {
      stopEnd();
      stopActivity();
    };
    await open(user(60));
    await goTo(58);
    press(AGAIN);
    await screen.findByLabelText("Vault code");
    await goTo(59.95);
    const answer = Promise.withResolvers<Response>();
    service.answers[PUT_KEY] = refusal ?? answer.promise;
    unlock();
    await waitFor(() => {
      expect(service.calls.map(({ name }) => name)).toContain(PUT_KEY);
    });
    await goTo(59.99);
    expect(lockedPage().isLocked).toBe(false);
    await goTo(60);
    const { isLocked } = lockedPage();
    // Without an end, the call would hold the activity of the next test.
    await act(() => {
      answer.resolve(Response.json({ code: "unlock_failed" }, { status: 409 }));
      return vi.advanceTimersByTimeAsync(100);
    });
    expect(isLocked).toBe(true);
  },
);

it("the input stays when the old end passes between the new unlock and the answer of /api/me", async () => {
  const stopActivity = stop;
  const stopEnd = watchVaultEnd(client);
  stop = () => {
    stopEnd();
    stopActivity();
  };
  await open(user(60));
  const input = screen.getByLabelText<HTMLInputElement>("TEST input");
  fireEvent.input(input, { target: { value: "TEST words" } });
  await goTo(58);
  press(AGAIN);
  await screen.findByLabelText("Vault code");
  await goTo(59.95);
  const answer = Promise.withResolvers<Response>();
  service.answers["GET /api/me"] = answer.promise;
  unlock();
  await waitFor(() => {
    expect(service.calls.map(({ name }) => name)).toContain(PUT_KEY);
  });
  await goTo(60 + 1 / 60);
  expect(lockedPage().isLocked).toBe(false);
  expect(screen.queryByRole("alertdialog")).toBeNull();
  answer.resolve(Response.json(user(75, 120)));
  await act(() => vi.advanceTimersByTimeAsync(5_000));
  expect(lockedPage().isLocked).toBe(false);
  expect(screen.queryByRole("alertdialog")).toBeNull();
  expect(input.isConnected).toBe(true);
  expect(input.value).toBe("TEST words");
});

it("Stay open that a call for a new session stops: no fault, and it can start again", async () => {
  await open();
  await goTo(13);
  let calls = 0;
  vi.stubGlobal("fetch", (_path: string, { signal }: RequestInit) => {
    calls += 1;
    const { promise, reject } = Promise.withResolvers<Response>();
    signal?.addEventListener("abort", () => {
      reject(new DOMException("TEST", "AbortError"));
    });
    return promise;
  });
  press("Stay open");
  expect(calls).toBe(1);
  await act(() => {
    holdActivity()();
    return vi.advanceTimersByTimeAsync(100);
  });
  expect(dialog()?.textContent).not.toContain("The server");
  press("Stay open");
  expect(calls).toBe(2);
});

it("while the new unlock runs, a key is no activity, also after Escape", async () => {
  await open(user(60));
  await goTo(58);
  press(AGAIN);
  await screen.findByLabelText("Vault code");
  const answer = Promise.withResolvers<Response>();
  service.answers[PUT_KEY] = answer.promise;
  service.answers[ACTIVITY] = user(73, 118);
  unlock();
  await waitFor(() => {
    expect(service.calls.map(({ name }) => name)).toContain(PUT_KEY);
  });
  await key("Escape");
  expect(screen.queryByRole("alertdialog")).toBeNull();
  await key("a");
  expect(activities()).toBe(0);

  answer.resolve(Response.json({ state: "USED" }));
  await act(() => vi.advanceTimersByTimeAsync(100));
  await key("a");
  expect(activities()).toBe(1);
});

it("the code goes away after an error, at Escape and at the lock", async () => {
  await open(user(60));
  await goTo(58);
  const field = () => screen.getByLabelText<HTMLInputElement>("Vault code");
  press(AGAIN);
  await screen.findByLabelText("Vault code");
  service.answers[PUT_KEY] = "unlock_failed";
  unlock();
  await screen.findByText("This key does not open your vault.");
  expect(field().value).toBe("");
  expect(dialog("Unlock again")).not.toBeNull();

  fireEvent.input(field(), { target: { value: VAULT_CODE } });
  await key("Escape");
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  await goTo(59);
  // It begins again, and not with the form.
  press(AGAIN);
  await screen.findByLabelText("Vault code");
  expect(field().value).toBe("");

  fireEvent.input(field(), { target: { value: VAULT_CODE } });
  await tell({ appState: "LOCKED", roles: [], version: "TEST-0.0.1" });
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  expect(screen.queryByRole("alertdialog")).toBeNull();
});

it("a damaged list of keys leaves only Lock now", async () => {
  await open(user(60));
  await goTo(58);
  press(AGAIN);
  await screen.findByLabelText("Vault code");
  service.answers[PUT_KEY] = "method_list_damaged";
  unlock();
  await screen.findByText("The list of your keys was changed in a wrong way.");
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  expect(screen.queryByRole("button", { name: "Unlock" })).toBeNull();
  press("Lock now");
  expect(lockNow).toHaveBeenCalledOnce();
});

it("has all texts in German", async () => {
  await open(user(60), "de");
  await goTo(58);
  expect(dialog("Ihre Sitzung endet bald")?.textContent).toContain(
    "in 2 Minuten, weil die Zeit dieser Sitzung um ist. Ein neues Entsperren beginnt eine neue Sitzung.",
  );
  press("Jetzt noch einmal entsperren");
  await screen.findByLabelText("Tresorcode");
  service.answers["GET /api/me"] = { ...user(60), loginEndsAt: atMinute(60) };
  fireEvent.input(screen.getByLabelText("Tresorcode"), {
    target: { value: VAULT_CODE },
  });
  press("Entsperren");
  const warning = await screen.findByRole("alertdialog", {
    name: "Ihre Anmeldung endet bald",
  });
  expect(warning.textContent).toContain("Ihr Tresor wird um ");
  expect(warning.textContent).toContain(
    " gesperrt, in 2 Minuten, weil dann Ihre Anmeldung endet. Ein neues Entsperren bringt keine Zeit mehr. Melden Sie sich danach neu an.",
  );
  expect(document.body.textContent).not.toMatch(
    /\b(warning|action|unlock|vault_code|vault)\.[a-z]/,
  );
});
