import { fireEvent, screen, within } from "@testing-library/react";
import { type ReactElement, useState } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Language } from "../../i18n/language";
import { renderWithText } from "../../test/renderWithText";
import { LiveRegions } from "./LiveRegions";
import { Table, type TableProps } from "./Table";
import { type Column, nextSort, type Sort, toggleKeys } from "./tableTypes";

interface Row {
  id: string;
  size: number;
}

const ROWS: readonly Row[] = [
  { id: "TEST-b", size: 1 },
  { id: "TEST-a", size: 2 },
];
const COLUMNS: readonly [Column<Row>, ...Column<Row>[]] = [
  { id: "name", label: "TEST Name", cell: ({ id }) => id, isSortable: true },
  {
    id: "size",
    label: "TEST Size",
    cell: ({ size }) => `${String(size)} TEST`,
    kind: "amount",
  },
  {
    id: "note",
    label: "TEST Note",
    cell: () => "TEST note",
    isOnlyInTable: true,
  },
  { id: "menu", label: "TEST Menu", cell: () => "TEST more", kind: "menu" },
];

function TestTable(props: Partial<TableProps<Row>>): ReactElement {
  return (
    <Table
      caption="TEST rows"
      columns={COLUMNS}
      rows={ROWS}
      rowKey={({ id }) => id}
      rowName={({ id }) => id}
      empty={<p>TEST empty</p>}
      {...props}
    />
  );
}

/** Keeps the sort and the selection, as a page does. */
function LiveTable(): ReactElement {
  const [sort, setSort] = useState<Sort>();
  const [keys, setKeys] = useState<ReadonlySet<string>>(new Set(["TEST-z"]));
  return (
    <>
      <TestTable
        sorting={{ sort, onChange: setSort }}
        selection={{ keys, onChange: setKeys }}
      />
      <p data-testid="keys">{[...keys].sort().join(" ")}</p>
    </>
  );
}

function renderTable(table: ReactElement, language: Language) {
  return renderWithText(<LiveRegions>{table}</LiveRegions>, language);
}

/** What the polite region of the app says. */
function said() {
  return within(screen.getByRole("status"));
}

function setRoom(width: number): void {
  vi.spyOn(Element.prototype, "clientWidth", "get").mockReturnValue(width);
}

function pressEnter(element: HTMLElement): void {
  fireEvent.keyDown(element, { key: "Enter" });
  fireEvent.keyUp(element, { key: "Enter" });
}

function checkbox(name: string): HTMLInputElement {
  return screen.getByRole("checkbox", { name });
}

beforeEach(() => {
  document.documentElement.style.fontSize = "16px";
});

describe("a table", () => {
  beforeEach(() => {
    setRoom(1000);
  });

  it("is a real table with a caption, heads and row names", async () => {
    await renderTable(<TestTable />, "en");
    const table = screen.getByRole("table", { name: "TEST rows" });
    const heads = within(table).getAllByRole("columnheader");
    expect(heads.map((head) => head.textContent)).toEqual([
      "TEST Name",
      "TEST Size",
      "TEST Note",
      "TEST Menu",
    ]);
    expect(
      within(table).getByRole("row", {
        name: "TEST-b 1 TEST TEST note TEST more",
      }),
    ).toBeDefined();
    expect(within(table).getAllByRole("rowheader")).toHaveLength(2);
    expect(screen.queryByRole("checkbox")).toBeNull();
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("sorts with the keyboard and says it", async () => {
    await renderTable(<LiveTable />, "en");
    const button = screen.getByRole("button", { name: "TEST Name" });
    const head = screen.getByRole("columnheader", { name: "TEST Name" });
    expect(head.hasAttribute("aria-sort")).toBe(false);
    button.focus();
    pressEnter(button);
    expect(head.getAttribute("aria-sort")).toBe("ascending");
    expect(said().getByText("Sorted by TEST Name, ascending")).toBeDefined();
    pressEnter(button);
    expect(head.getAttribute("aria-sort")).toBe("descending");
    expect(said().getByText("Sorted by TEST Name, descending")).toBeDefined();
    expect(document.activeElement).toBe(button);
  });

  it("says nothing about a sort that nobody asked for", async () => {
    await renderTable(
      <TestTable
        sorting={{
          sort: { columnId: "name", direction: "ascending" },
          onChange: vi.fn(),
        }}
      />,
      "en",
    );
    expect(screen.queryByText(/Sorted by/)).toBeNull();
  });

  it("selects one row and all rows, and keeps the keys of other pages", async () => {
    await renderTable(<LiveTable />, "en");
    const all = checkbox("Select all");
    expect([all.checked, all.indeterminate]).toEqual([false, false]);

    fireEvent.click(checkbox("Select TEST-a"));
    expect(screen.getByTestId("keys").textContent).toBe("TEST-a TEST-z");
    expect([all.checked, all.indeterminate]).toEqual([false, true]);

    fireEvent.click(all);
    expect(screen.getByTestId("keys").textContent).toBe("TEST-a TEST-b TEST-z");
    expect([all.checked, all.indeterminate]).toEqual([true, false]);

    fireEvent.click(all);
    expect(screen.getByTestId("keys").textContent).toBe("TEST-z");
    expect(checkbox("Select TEST-a").checked).toBe(false);
  });

  it("keeps the old rows while new ones load", async () => {
    await renderTable(<TestTable isLoading />, "en");
    const table = screen.getByRole("table");
    expect(table.parentElement?.getAttribute("aria-busy")).toBe("true");
    expect(screen.getByText("TEST-a")).toBeDefined();
    expect(await said().findByText("Loading")).toBeDefined();
  });

  it("without rows shows grey rows while it loads, and then why it is empty", async () => {
    const { container, unmount } = await renderTable(
      <TestTable rows={[]} isLoading />,
      "de",
    );
    expect(container.querySelectorAll("i")).toHaveLength(10);
    expect(await said().findAllByText("Wird geladen")).toHaveLength(1);
    expect(screen.queryByText("TEST empty")).toBeNull();
    unmount();
    await renderTable(<TestTable rows={[]} />, "de");
    expect(screen.getByText("TEST empty")).toBeDefined();
    expect(screen.queryByRole("table")).toBeNull();
    expect(screen.queryByText("Wird geladen")).toBeNull();
  });
});

describe("a table without room", () => {
  beforeEach(() => {
    setRoom(320);
  });

  it("is a list of cards with the same columns", async () => {
    await renderTable(<TestTable rows={ROWS.slice(0, 1)} />, "en");
    expect(screen.queryByRole("table")).toBeNull();
    const list = screen.getByRole("list", { name: "TEST rows" });
    const card = within(within(list).getByRole("listitem"));
    expect(card.getByText("TEST-b")).toBeDefined();
    expect(card.getByRole("term").textContent).toBe("TEST Size");
    expect(card.getByRole("definition").textContent).toBe("1 TEST");
    expect(card.getByText("TEST more")).toBeDefined();
  });

  it("sorts with the keyboard, and the button says the direction", async () => {
    await renderTable(<LiveTable />, "en");
    const button = screen.getByRole("button", { name: "TEST Name" });
    pressEnter(button);
    expect(screen.getByRole("button", { name: "TEST Name ascending" })).toBe(
      button,
    );
    expect(screen.getByText("Sorted by TEST Name, ascending")).toBeDefined();
  });

  it("selects a card", async () => {
    await renderTable(<LiveTable />, "de");
    fireEvent.click(checkbox("TEST-b auswählen"));
    expect(screen.getByTestId("keys").textContent).toBe("TEST-b TEST-z");
    expect(checkbox("Alle auswählen").indeterminate).toBe(true);
  });

  it("stays a table if its limit is lower", async () => {
    await renderTable(<TestTable cardsBelow={20} />, "en");
    expect(screen.getByRole("table")).toBeDefined();
  });
});

it("a press on another column begins with ascending", () => {
  const byName: Sort = { columnId: "name", direction: "ascending" };
  expect(nextSort(byName, "size")).toEqual({
    columnId: "size",
    direction: "ascending",
  });
  expect(nextSort({ ...byName, direction: "descending" }, "name")).toEqual(
    byName,
  );
});

it("a press changes no other key", () => {
  const keys = new Set(["TEST-a", "TEST-z"]);
  expect([...toggleKeys(keys, ["TEST-a", "TEST-b"])]).toEqual([
    "TEST-a",
    "TEST-z",
    "TEST-b",
  ]);
  expect([...toggleKeys(keys, ["TEST-a"])]).toEqual(["TEST-z"]);
  expect(keys.size).toBe(2);
});
