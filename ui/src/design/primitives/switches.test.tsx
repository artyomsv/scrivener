import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { renderWithText } from "../../test/renderWithText";
import { Button } from "./Button";
import { Disclosure } from "./Disclosure";
import { IconButton } from "./IconButton";
import { LinkTabs } from "./LinkTabs";
import { Menu } from "./Menu";
import { Tabs } from "./Tabs";
import { Tooltip } from "./Tooltip";

/** As with the Tab key: without a key before it, React Aria shows no tooltip. */
function focusWithKey(element: HTMLElement): void {
  fireEvent.keyDown(document.body, { key: "Tab" });
  act(() => {
    element.focus();
  });
}

describe("a menu", () => {
  const onAction = vi.fn();
  const groups = [
    { title: "TEST title", entries: [{ label: "TEST go", href: "#TEST" }] },
    {
      entries: [{ label: "TEST delete", danger: true, onAction }],
    },
  ] as const;

  it.each(["icon", "text"] as const)("opens from its %s", async (look) => {
    await renderWithText(
      <Menu label="TEST menu" look={look} groups={groups} />,
      "en",
    );
    expect(screen.queryByRole("menu")).toBeNull();
    const button = screen.getByRole("button", { name: "TEST menu" });
    fireEvent.click(button);
    expect(button.getAttribute("aria-expanded")).toBe("true");
    const menu = screen.getByRole("menu", { name: "TEST menu" });
    const items = within(menu).getAllByRole("menuitem");
    expect(items.map((item) => item.textContent)).toEqual([
      "TEST go",
      "TEST delete",
    ]);
    expect(items[0]?.getAttribute("href")).toBe("#TEST");
    expect(
      within(menu).getByRole("group", { name: "TEST title" }),
    ).toBeDefined();
  });

  it("does the action once and closes", async () => {
    await renderWithText(<Menu label="TEST menu" groups={groups} />, "en");
    fireEvent.click(screen.getByRole("button", { name: "TEST menu" }));
    fireEvent.click(screen.getByRole("menuitem", { name: "TEST delete" }));
    expect(onAction).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("menu")).toBeNull();
  });
});

it("tabs show the content of one tab", () => {
  render(
    <Tabs
      label="TEST tabs"
      tabs={[
        { id: "a", label: "TEST a", count: 0, content: "TEST content a" },
        { id: "b", label: "TEST b", content: "TEST content b" },
      ]}
    />,
  );
  expect(screen.getByRole("tablist", { name: "TEST tabs" })).toBeDefined();
  const first = screen.getByRole("tab", { name: "TEST a 0" });
  const second = screen.getByRole("tab", { name: "TEST b" });
  expect(first.getAttribute("aria-selected")).toBe("true");
  expect(screen.getByRole("tabpanel").textContent).toBe("TEST content a");
  fireEvent.click(second);
  expect(second.getAttribute("aria-selected")).toBe("true");
  expect(screen.getByRole("tabpanel").textContent).toBe("TEST content b");
});

it("link tabs mark the open page", () => {
  render(
    <LinkTabs
      label="TEST year"
      current="/b"
      links={[
        { href: "/a", label: "TEST a", count: 2 },
        { href: "/b", label: "TEST b" },
      ]}
    />,
  );
  const links = within(
    screen.getByRole("navigation", { name: "TEST year" }),
  ).getAllByRole("link");
  expect(links.map((link) => link.getAttribute("aria-current"))).toEqual([
    null,
    "page",
  ]);
  expect(links.map((link) => link.getAttribute("href"))).toEqual(["/a", "/b"]);
  expect(links[0]?.textContent).toBe("TEST a 2");
});

it("a disclosure opens and closes", () => {
  render(
    <>
      <Disclosure title="TEST title" side="TEST side">
        TEST content
      </Disclosure>
      <Disclosure startsOpen title="TEST other">
        TEST other content
      </Disclosure>
    </>,
  );
  const details = screen.getByText("TEST content").closest("details");
  expect(details?.open).toBe(false);
  fireEvent.click(screen.getByText("TEST title"));
  expect(details?.open).toBe(true);
  fireEvent.click(screen.getByText("TEST side"));
  expect(details?.open).toBe(false);
  expect(screen.getByText("TEST other content").closest("details")?.open).toBe(
    true,
  );
});

describe("a tooltip", () => {
  it("opens with the focus and closes with Escape", () => {
    render(
      <Tooltip text="TEST hint">
        <Button>TEST button</Button>
      </Tooltip>,
    );
    const button = screen.getByRole("button");
    expect(screen.queryByRole("tooltip")).toBeNull();
    focusWithKey(button);
    const tooltip = screen.getByRole("tooltip");
    expect(tooltip.textContent).toBe("TEST hint");
    expect(button.getAttribute("aria-describedby")).toBe(tooltip.id);
    fireEvent.keyDown(button, { key: "Escape" });
    expect(screen.queryByRole("tooltip")).toBeNull();
    expect(document.activeElement).toBe(button);
  });

  it("of an icon button shows its name, and it is not read twice", () => {
    render(<IconButton icon="more" label="TEST more" />);
    const button = screen.getByRole("button", { name: "TEST more" });
    focusWithKey(button);
    expect(screen.getByRole("tooltip").textContent).toBe("TEST more");
    expect(button.getAttribute("aria-describedby")).toBe("");
  });
});
