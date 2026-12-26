import { act, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LanguageProvider } from "../../i18n/LanguageProvider";
import { switchLanguage } from "../../i18n/switchLanguage";
import { EmptyState } from "./EmptyState";
import { ErrorPanel } from "./ErrorPanel";
import { type ForgetPort, LiveRegions, useAnnouncer } from "./LiveRegions";
import { Meter } from "./Meter";
import { NoticeBar } from "./NoticeBar";
import { Progress } from "./Progress";
import { Skeleton } from "./Skeleton";
import { Toasts, useToast } from "./Toasts";

beforeEach(async () => {
  await switchLanguage("en");
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

function inApp(part: ReactNode, onForget?: ForgetPort) {
  return (
    <LanguageProvider>
      <LiveRegions onForget={onForget}>
        <Toasts onForget={onForget}>{part}</Toasts>
      </LiveRegions>
    </LanguageProvider>
  );
}

function wait(milliseconds: number): void {
  act(() => {
    vi.advanceTimersByTime(milliseconds);
  });
}

function spoken(role: "status" | "alert"): (string | null)[] {
  return [...screen.getByRole(role).children].map((line) => line.textContent);
}

describe("the live regions", () => {
  function Speaker() {
    const { announce } = useAnnouncer();
    return (
      <button
        onClick={(event) => {
          announce("TEST text", event.shiftKey ? "assertive" : "polite");
        }}
      >
        TEST speak
      </button>
    );
  }

  it("are there from the start, one of each kind", () => {
    render(inApp(null));
    expect(spoken("status")).toEqual([]);
    expect(spoken("alert")).toEqual([]);
  });

  it("get each message as a new element and drop it later", () => {
    render(inApp(<Speaker />));
    const button = screen.getByRole("button");
    fireEvent.click(button);
    const first = screen.getByRole("status").firstElementChild;
    fireEvent.click(button);
    expect(spoken("status")).toEqual(["TEST text", "TEST text"]);
    expect(screen.getByRole("status").firstElementChild).toBe(first);
    expect(spoken("alert")).toEqual([]);
    wait(7000);
    expect(spoken("status")).toEqual([]);
  });

  it("have an own place for what interrupts", () => {
    render(inApp(<Speaker />));
    fireEvent.click(screen.getByRole("button"), { shiftKey: true });
    expect(spoken("alert")).toEqual(["TEST text"]);
    expect(spoken("status")).toEqual([]);
  });

  it("are needed by the parts that speak", () => {
    expect(() => renderToStaticMarkup(<Speaker />)).toThrow("No LiveRegions");
  });
});

describe("loading", () => {
  function parts(count: number) {
    return inApp(
      Array.from({ length: count }, (_, part) => <Skeleton key={part} />),
    );
  }

  it("is announced once for all parts", () => {
    const { rerender } = render(parts(3));
    wait(199);
    expect(spoken("status")).toEqual([]);
    wait(1);
    expect(spoken("status")).toEqual(["Loading"]);
    // One part is ready, another one starts, and then a part starts after all were ready.
    rerender(parts(2));
    rerender(parts(4));
    wait(500);
    rerender(parts(0));
    wait(999);
    rerender(parts(1));
    wait(500);
    expect(spoken("status")).toEqual(["Loading"]);
  });

  it("is announced again when it is another loading", () => {
    const { rerender } = render(parts(1));
    wait(200);
    rerender(parts(0));
    wait(1000);
    rerender(parts(1));
    wait(200);
    expect(spoken("status")).toEqual(["Loading", "Loading"]);
  });

  it("shows and says nothing when it is short", () => {
    const { container, rerender } = render(parts(1));
    const region = container.querySelector('[aria-busy="true"]');
    expect(region?.className).not.toBe("");
    wait(199);
    expect(region?.className).not.toBe("");
    rerender(parts(0));
    wait(1000);
    expect(spoken("status")).toEqual([]);
  });

  it("shows the shapes after 200 ms and says what runs", () => {
    const { container } = render(
      inApp(<Skeleton title="TEST runs">TEST more</Skeleton>),
    );
    wait(200);
    const region = container.querySelector('[aria-busy="true"]');
    expect(region?.className).toBe("");
    expect(region?.textContent).toBe("TEST runsTEST moreLoading");
  });
});

describe("a toast", () => {
  function ToastButton() {
    const showToast = useToast();
    return (
      <button
        onClick={() => {
          showToast("TEST saved");
        }}
      >
        TEST save
      </button>
    );
  }

  function showToasts(count = 1): HTMLElement {
    render(inApp(<ToastButton />));
    const button = screen.getByRole("button", { name: "TEST save" });
    button.focus();
    for (let shown = 0; shown < count; shown++) fireEvent.click(button);
    return button;
  }

  it("goes away at a lock, also for a screen reader", () => {
    const forgets = new Set<() => void>();
    render(
      inApp(<ToastButton />, (forget) => {
        forgets.add(forget);
        return () => {
          forgets.delete(forget);
        };
      }),
    );
    fireEvent.click(screen.getByRole("button", { name: "TEST save" }));
    expect(screen.getAllByText("TEST saved")).toHaveLength(2);
    act(() => {
      for (const forget of forgets) forget();
    });
    expect(screen.queryByText("TEST saved")).toBeNull();
  });

  function toasts(): HTMLElement[] {
    const place = screen.queryByRole("region", { name: "Messages" });
    return place === null ? [] : within(place).getAllByRole("listitem");
  }

  function closeButton(): HTMLElement {
    const [first] = screen.getAllByRole("button", { name: "Close" });
    if (first === undefined) throw new Error("No toast");
    return first;
  }

  it("is read by the polite region and stays 6 s", () => {
    showToasts();
    expect(spoken("status")).toEqual(["TEST saved"]);
    expect(toasts().map((toast) => toast.textContent)).toEqual(["TEST saved"]);
    wait(5999);
    expect(toasts()).toHaveLength(1);
    wait(1);
    expect(toasts()).toHaveLength(0);
  });

  it("stops its time while the pointer is on it", () => {
    showToasts();
    wait(4000);
    const [toast] = toasts();
    if (toast === undefined) throw new Error("No toast");
    fireEvent.pointerEnter(toast);
    wait(60_000);
    expect(toasts()).toHaveLength(1);
    fireEvent.pointerLeave(toast);
    wait(1999);
    expect(toasts()).toHaveLength(1);
    wait(1);
    expect(toasts()).toHaveLength(0);
  });

  it("stops its time while it has the focus", () => {
    const button = showToasts();
    act(() => {
      closeButton().focus();
    });
    wait(60_000);
    expect(toasts()).toHaveLength(1);
    act(() => {
      button.focus();
    });
    wait(6000);
    expect(toasts()).toHaveLength(0);
  });

  it("gives the focus back when the user closes it", () => {
    const button = showToasts(2);
    act(() => {
      closeButton().focus();
    });
    fireEvent.click(closeButton());
    expect(toasts()).toHaveLength(1);
    expect(document.activeElement).toBe(button);
  });

  it("leaves the focus alone when its time is over", () => {
    const button = showToasts();
    wait(3000);
    fireEvent.click(button);
    act(() => {
      screen.getAllByRole("button", { name: "Close" }).at(-1)?.focus();
    });
    const focused = document.activeElement;
    wait(3000);
    expect(toasts()).toHaveLength(1);
    expect(document.activeElement).toBe(focused);
  });

  it("pushes out the oldest one, but never the one with the focus", () => {
    const button = showToasts(4);
    expect(toasts()).toHaveLength(3);
    act(() => {
      closeButton().focus();
    });
    fireEvent.click(button);
    expect(toasts()).toHaveLength(4);
    expect(toasts()[0]?.contains(document.activeElement)).toBe(true);
  });
});

describe("an error panel", () => {
  const requestId = "00000000-0000-4000-8000-000000000000";

  it("shows the text of the code, the way on and the request ID", () => {
    const onTryAgain = vi.fn();
    render(
      inApp(
        <ErrorPanel
          title="TEST part is missing."
          error={{ code: "service_unavailable", requestId }}
          onTryAgain={onTryAgain}
        />,
      ),
    );
    const sentence = "The service is not ready. Your data is not lost.";
    expect(screen.getByText(sentence)).toBeDefined();
    expect(spoken("alert")).toEqual([`TEST part is missing. ${sentence}`]);
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect(onTryAgain).toHaveBeenCalledTimes(1);

    const details = screen.getByText(`Request ${requestId}`).closest("details");
    expect(details?.open).toBe(false);
    fireEvent.click(screen.getByText("Details"));
    expect(details?.open).toBe(true);
  });

  it("without a request ID has no details", () => {
    render(
      inApp(
        <ErrorPanel
          level={3}
          title="TEST"
          error={{ code: "network" }}
          onTryAgain={vi.fn()}
        />,
      ),
    );
    expect(screen.getByRole("heading", { level: 3 }).textContent).toBe("TEST");
    expect(screen.queryByText("Details")).toBeNull();
  });
});

it.each([
  ["info", []],
  ["success", []],
  ["warning", []],
  ["danger", ["TEST title. TEST text."]],
] as const)("a notice with the tone %s interrupts with %j", (tone, texts) => {
  const { container } = render(
    inApp(
      <NoticeBar
        tone={tone}
        title="TEST title."
        actions={<a href="#a">TEST</a>}
      >
        TEST text.
      </NoticeBar>,
    ),
  );
  expect(spoken("alert")).toEqual(texts);
  expect(spoken("status")).toEqual([]);
  expect(container.textContent).toContain("TEST title. TEST text.TEST");
  expect(container.querySelector("svg")).not.toBeNull();
});

it("an empty state has a title, a sentence and the next step", () => {
  render(
    inApp(
      <EmptyState title="TEST empty" action={<button>TEST add</button>}>
        TEST reason
      </EmptyState>,
    ),
  );
  expect(screen.getByRole("heading", { name: "TEST empty" })).toBeDefined();
  expect(screen.getByText("TEST reason")).toBeDefined();
  expect(screen.getByRole("button", { name: "TEST add" })).toBeDefined();
});

describe("a bar", () => {
  it("without its value in words does not compile", () => {
    const planted = [
      // @ts-expect-error A meter needs its value in words.
      <Meter key="a" label="TEST" parts={[]} />,
      // @ts-expect-error A progress needs its value in words.
      <Progress key="b" label="TEST" value={0} max={1} />,
    ];
    expect(planted).toHaveLength(2);
  });

  it("of a meter gives the sum of its parts and the words", () => {
    render(
      <Meter
        label="TEST cost"
        text="TEST words"
        parts={[{ percent: 25 }, { percent: 90, look: "lines" }]}
      />,
    );
    const meter = screen.getByRole("meter", { name: "TEST cost" });
    expect(meter.getAttribute("aria-valuenow")).toBe("100");
    expect(meter.getAttribute("aria-valuetext")).toBe("TEST words");
    expect(screen.getByText("TEST words")).toBeDefined();
  });

  it.each([
    [1, 4, "25%"],
    [0, 0, "0%"],
  ])("of a progress shows %d of %d as %s", (value, max, width) => {
    render(<Progress label="TEST" text="TEST words" value={value} max={max} />);
    const bar = screen.getByRole("progressbar", { name: "TEST" });
    expect(bar.getAttribute("aria-valuenow")).toBe(String(value));
    expect(bar.getAttribute("aria-valuemax")).toBe(String(max));
    expect(bar.getAttribute("aria-valuetext")).toBe("TEST words");
    expect(bar.querySelector("i")?.style.width).toBe(width);
  });
});
