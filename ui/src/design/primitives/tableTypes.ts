import type { ReactNode } from "react";

/** One column. The table and the cards read the same list. */
export interface Column<Row> {
  id: string;
  /** The word at the head of the column, and beside the value on a card. */
  label: string;
  cell: (row: Row) => ReactNode;
  /** The user can sort by it. Without "sorting" at the table this has no effect. */
  isSortable?: boolean;
  /** "amount" stands on the right. "menu" is the menu of the row and shows no word at its head. */
  kind?: "text" | "amount" | "menu";
  /** Leaves the value out on a card. */
  isOnlyInTable?: boolean;
}

export interface Sort {
  columnId: string;
  direction: "ascending" | "descending";
}

export interface Sorting {
  /** Undefined: the rows have an order that is not the one of a column. */
  sort: Sort | undefined;
  /** The caller brings the rows in the new order. */
  onChange: (sort: Sort) => void;
}

export interface Selection {
  keys: ReadonlySet<string>;
  /** Gets all keys. Keys of rows on other pages stay in it. */
  onChange: (keys: ReadonlySet<string>) => void;
}

/** What Table and CardList have in common. */
export interface ListProps<Row> {
  /** Says what the rows are. A screen reader reads it as the name of the list. */
  caption: string;
  /** The first column is the name of the row, and the title of its card. */
  columns: readonly [Column<Row>, ...Column<Row>[]];
  rows: readonly Row[];
  rowKey: (row: Row) => string;
  /** The row in words, for the name of its checkbox. */
  rowName: (row: Row) => string;
  sorting?: Sorting | undefined;
  selection?: Selection | undefined;
}

/** The sort after a press on this column: first ascending, then the other way round. */
export function nextSort(sort: Sort | undefined, columnId: string): Sort {
  const isAscending =
    sort?.columnId === columnId && sort.direction === "ascending";
  return { columnId, direction: isAscending ? "descending" : "ascending" };
}

/** The keys after a press on one checkbox, or on the one for all rows of this page. */
export function toggleKeys(
  keys: ReadonlySet<string>,
  pressed: readonly string[],
): ReadonlySet<string> {
  const areAllIn = pressed.every((key) => keys.has(key));
  return areAllIn
    ? new Set([...keys].filter((key) => !pressed.includes(key)))
    : new Set([...keys, ...pressed]);
}
