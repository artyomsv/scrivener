import { fireEvent, render, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { describe, expect, it, vi } from "vitest";
import { Button, type ButtonProps } from "./Button";
import { IconButton } from "./IconButton";

function showButton(props: Omit<ButtonProps, "children"> = {}) {
  const view = render(<Button {...props}>TEST button</Button>);
  return { ...view, button: screen.getByRole("button") };
}

function pressEnter(element: HTMLElement): void {
  fireEvent.keyDown(element, { key: "Enter" });
  fireEvent.keyUp(element, { key: "Enter" });
}

/** The text of the element that aria-describedby names. */
function descriptionOf(element: HTMLElement): string | null | undefined {
  const id = element.getAttribute("aria-describedby");
  return id === null ? null : document.getElementById(id)?.textContent;
}

describe("a button", () => {
  it("works with a click and with the keyboard", () => {
    const onPress = vi.fn();
    const { button } = showButton({ onPress, icon: "tick", iconAfter: "down" });
    fireEvent.click(button);
    expect(onPress).toHaveBeenCalledTimes(1);
    pressEnter(button);
    expect(onPress).toHaveBeenCalledTimes(2);
    expect(screen.getByRole("button", { name: "TEST button" })).toBe(button);
    expect(button.getAttribute("aria-disabled")).toBeNull();
    expect(button.querySelectorAll('svg[aria-hidden="true"]')).toHaveLength(2);
  });

  it("without a name does not compile", () => {
    const planted: ReactElement[] = [
      // @ts-expect-error A button needs its words.
      <Button key="a" kind="primary" />,
      // @ts-expect-error A button with only an icon needs a name.
      <IconButton key="b" icon="more" />,
    ];
    expect(planted).toHaveLength(2);
  });

  it("with only an icon has its name for a screen reader", () => {
    const onPress = vi.fn();
    render(<IconButton icon="more" label="TEST more" onPress={onPress} />);
    fireEvent.click(screen.getByRole("button", { name: "TEST more" }));
    expect(onPress).toHaveBeenCalledTimes(1);
  });
});

describe("a button that is off", () => {
  const offReason = "TEST reason";

  it("can get the focus and shows its reason", () => {
    const { button } = showButton({ offReason });
    button.focus();
    expect(document.activeElement).toBe(button);
    expect(button.hasAttribute("disabled")).toBe(false);
    expect(button.getAttribute("aria-disabled")).toBe("true");
    expect(descriptionOf(button)).toBe(offReason);
    expect(screen.getByText(offReason)).toBeDefined();
  });

  it("can point to a visible text with the reason", () => {
    const onPress = vi.fn();
    render(
      <>
        <p id="TEST-reason">TEST visible reason</p>
        <Button offReasonId="TEST-reason" onPress={onPress}>
          TEST button
        </Button>
      </>,
    );
    const button = screen.getByRole("button");
    fireEvent.click(button);
    expect(onPress).not.toHaveBeenCalled();
    expect(button.getAttribute("aria-disabled")).toBe("true");
    expect(descriptionOf(button)).toBe("TEST visible reason");
  });

  it("does nothing", () => {
    const onPress = vi.fn();
    const { button } = showButton({ offReason, onPress });
    fireEvent.click(button);
    pressEnter(button);
    expect(onPress).not.toHaveBeenCalled();
  });

  it("does nothing for a press that began before it turned on", () => {
    const onPress = vi.fn();
    const { button, rerender } = showButton({ offReason, onPress });
    fireEvent.keyDown(button, { key: "Enter" });
    rerender(<Button onPress={onPress}>TEST button</Button>);
    fireEvent.keyUp(button, { key: "Enter" });
    expect(onPress).not.toHaveBeenCalled();
    pressEnter(button);
    expect(onPress).toHaveBeenCalledTimes(1);
  });

  it("keeps the focus when it turns off and on", () => {
    const { button, rerender } = showButton();
    button.focus();
    rerender(<Button offReason={offReason}>TEST button</Button>);
    expect(document.activeElement).toBe(button);
    expect(descriptionOf(button)).toBe(offReason);
    rerender(<Button>TEST button</Button>);
    expect(document.activeElement).toBe(button);
    expect(descriptionOf(button)).toBeNull();
    expect(screen.queryByText(offReason)).toBeNull();
  });
});

describe("a busy button", () => {
  it("keeps the focus and does nothing", () => {
    const onPress = vi.fn();
    const { button, rerender } = showButton({ onPress });
    button.focus();
    rerender(
      <Button busy icon="tick" onPress={onPress}>
        TEST runs
      </Button>,
    );
    fireEvent.click(button);
    pressEnter(button);
    expect(onPress).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(button);
    expect(button.getAttribute("aria-disabled")).toBe("true");
    expect(button.textContent).toBe("TEST runs");
    // The squares stand in the place of the icon.
    expect(button.querySelectorAll("svg")).toHaveLength(0);
    expect(button.querySelectorAll("i")).toHaveLength(3);
  });
});

const FORM_STATES: [
  times: number,
  state: string,
  props: Pick<ButtonProps, "busy" | "offReason">,
][] = [
  [1, "is ready", {}],
  [0, "is busy", { busy: true }],
  [0, "is off", { offReason: "TEST" }],
];

it.each(FORM_STATES)("sends a form %d times when it %s", (times, _, props) => {
  const onSubmit = vi.fn((event: { preventDefault: () => void }) => {
    event.preventDefault();
  });
  render(
    <form onSubmit={onSubmit}>
      <Button type="submit" {...props}>
        TEST send
      </Button>
    </form>,
  );
  fireEvent.click(screen.getByRole("button"));
  expect(onSubmit).toHaveBeenCalledTimes(times);
});
