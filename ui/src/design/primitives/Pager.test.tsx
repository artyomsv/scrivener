import { fireEvent, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { renderWithText } from "../../test/renderWithText";
import { Pager } from "./Pager";

async function showPager(offset: number, total: number, limit = 50) {
  const onChange = vi.fn();
  await renderWithText(
    <Pager page={{ total, offset, limit }} onChange={onChange} />,
    "en",
  );
  return {
    onChange,
    previous: screen.getByRole("button", { name: "Previous" }),
    next: screen.getByRole("button", { name: "Next" }),
  };
}

function isOff(button: HTMLElement): boolean {
  return button.getAttribute("aria-disabled") === "true";
}

describe("a pager", () => {
  it.each([
    ["1 of 1", 0, 0, 50],
    ["1 of 1", 0, 50, 50],
    ["1 of 2", 0, 51, 50],
    ["2 of 2", 50, 51, 50],
    ["2 of 3", 200, 401, 200],
  ])("says %s at offset %d of %d", async (words, offset, total, limit) => {
    const { previous, next } = await showPager(offset, total, limit);
    expect(screen.getByText(words)).toBeDefined();
    expect(isOff(previous)).toBe(offset === 0);
    expect(isOff(next)).toBe(offset + limit >= total);
  });

  it("goes one page back and forward", async () => {
    const { onChange, previous, next } = await showPager(50, 150);
    fireEvent.click(previous);
    fireEvent.click(next);
    expect(onChange.mock.calls).toEqual([[0], [100]]);
  });

  it("at the end keeps the focus and names the reason", async () => {
    const { onChange, next } = await showPager(50, 60);
    next.focus();
    fireEvent.click(next);
    expect(onChange).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(next);
    const id = next.getAttribute("aria-describedby") ?? "";
    expect(document.getElementById(id)?.textContent).toBe("2 of 2");
  });

  it("behind the last page goes back to the last one", async () => {
    const { onChange, previous, next } = await showPager(150, 60);
    expect(screen.getByText("4 of 4")).toBeDefined();
    expect(isOff(next)).toBe(true);
    fireEvent.click(previous);
    expect(onChange).toHaveBeenCalledWith(50);
  });

  it("shows how many there are and that the next page loads", async () => {
    await renderWithText(
      <Pager
        page={{ total: 60, offset: 0, limit: 50 }}
        count="TEST 60"
        isLoading
        onChange={vi.fn()}
      />,
      "de",
    );
    expect(screen.getByRole("navigation", { name: "Seiten" })).toBeDefined();
    expect(screen.getByText("1 von 2")).toBeDefined();
    expect(screen.getByText("TEST 60")).toBeDefined();
    expect(screen.getByText("Wird geladen")).toBeDefined();
  });
});
