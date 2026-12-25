import { act, fireEvent, render, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { i18n } from "../../i18n/i18n";
import { LanguageProvider } from "../../i18n/LanguageProvider";
import { LANGUAGES } from "../../i18n/language";
import { switchLanguage } from "../../i18n/switchLanguage";
import { OldBrowserScreen, StartErrorScreen } from "./startScreens";

beforeEach(async () => {
  await switchLanguage("en");
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

function show(element: ReactElement) {
  return render(element, { wrapper: LanguageProvider });
}

async function wait(seconds: number): Promise<void> {
  // One by one: each second starts the timer of the next one.
  for (let second = 0; second < seconds; second++) {
    await act(() => vi.advanceTimersByTimeAsync(1000));
  }
}

function text(): string {
  return (
    screen.getByRole("heading", { level: 1 }).closest("section")?.textContent ??
    ""
  );
}

describe("X1 no connection at the start", () => {
  it("tries again by itself with a growing pause", async () => {
    const onTryAgain = vi.fn(() => Promise.resolve());
    show(
      <StartErrorScreen
        error={{ status: 0, code: "network" }}
        onTryAgain={onTryAgain}
      />,
    );
    expect(text()).toContain("The app cannot reach the server.");
    expect(text()).toContain("The app tries again by itself in 5 seconds.");
    expect(screen.getByText("5").localName).toBe("b");
    await wait(4);
    expect(text()).toContain("in 1 second.");
    expect(onTryAgain).not.toHaveBeenCalled();
    await wait(1);
    expect(onTryAgain).toHaveBeenCalledTimes(1);
    const pauses = [10, 20, 40, 60, 60];
    for (const [index, pause] of pauses.entries()) {
      expect(text()).toContain(`in ${String(pause)} seconds.`);
      await wait(pause - 1);
      expect(onTryAgain).toHaveBeenCalledTimes(index + 1);
      await wait(1);
      expect(onTryAgain).toHaveBeenCalledTimes(index + 2);
    }
  });

  it("does not start a second try while one runs", async () => {
    const running = Promise.withResolvers<undefined>();
    const onTryAgain = vi.fn(() => running.promise.then(() => undefined));
    show(
      <StartErrorScreen
        error={{ status: 0, code: "network" }}
        onTryAgain={onTryAgain}
      />,
    );
    const button = screen.getByRole("button", { name: "Try again" });
    fireEvent.click(button);
    fireEvent.click(button);
    await wait(30);
    expect(onTryAgain).toHaveBeenCalledOnce();
    expect(text()).toContain("The app tries again now.");
    // Also a try that failed ends.
    await act(async () => {
      running.reject(new Error("TEST"));
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(text()).toContain("in 10 seconds.");
  });

  it("stops when the screen goes away", async () => {
    const onTryAgain = vi.fn(() => Promise.resolve());
    const { unmount } = show(
      <StartErrorScreen
        error={{ status: 0, code: "network" }}
        onTryAgain={onTryAgain}
      />,
    );
    unmount();
    await wait(10);
    expect(onTryAgain).not.toHaveBeenCalled();
  });
});

it("X2 counts down the time that the service named", async () => {
  const onTryAgain = vi.fn(() => Promise.resolve());
  show(
    <StartErrorScreen
      error={{
        status: 503,
        code: "service_unavailable",
        retryAfterSeconds: 30,
      }}
      onTryAgain={onTryAgain}
    />,
  );
  expect(text()).toContain("The service is not ready.");
  expect(text()).toContain("Your data is not lost.");
  expect(text()).toContain("The app tries again in 30 seconds.");
  await wait(29);
  expect(onTryAgain).not.toHaveBeenCalled();
  await wait(1);
  expect(onTryAgain).toHaveBeenCalledOnce();
});

it("X3 waits for the user", async () => {
  const onTryAgain = vi.fn(() => Promise.resolve());
  show(
    <StartErrorScreen
      error={{ status: 503, code: "login_service_unavailable" }}
      onTryAgain={onTryAgain}
    />,
  );
  expect(text()).toContain("The login service does not answer.");
  await wait(120);
  expect(onTryAgain).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Try again" }));
  expect(onTryAgain).toHaveBeenCalledOnce();
  await wait(1);
  fireEvent.click(screen.getByRole("button", { name: "Try again" }));
  expect(onTryAgain).toHaveBeenCalledTimes(2);
});

it("another code has no start screen", () => {
  const { container } = show(
    <StartErrorScreen
      error={{ status: 500, code: "internal_error" }}
      onTryAgain={() => Promise.resolve()}
    />,
  );
  expect(container.textContent).toBe("");
});

it("X6 lists only what is missing", () => {
  const onPrivacy = vi.fn();
  show(<OldBrowserScreen missing={["tabMessages"]} onPrivacy={onPrivacy} />);
  expect(
    screen.getAllByRole("listitem").map((item) => item.textContent),
  ).toEqual([
    "Messages between tabsA lock in one tab would not reach the others.",
  ]);
  fireEvent.click(
    screen.getByRole("button", { name: "Read the privacy page" }),
  );
  expect(onPrivacy).toHaveBeenCalledOnce();
});

it.each(LANGUAGES)(
  "gives the focus to the heading and names the page in %s",
  async (language) => {
    vi.useRealTimers();
    await switchLanguage(language);
    show(
      <OldBrowserScreen
        missing={["encryption", "tabMessages"]}
        onPrivacy={() => undefined}
      />,
    );
    const heading = screen.getByRole("heading", { level: 1 });
    expect(document.activeElement).toBe(heading);
    expect(document.title).toBe(
      `${heading.textContent} - ${i18n._("app.name")}`,
    );
    expect(screen.getAllByRole("listitem")).toHaveLength(2);
    expect(text()).not.toMatch(/screen\.|</);
  },
);
