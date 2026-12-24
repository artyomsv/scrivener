import {
  type ReactElement,
  type ReactNode,
  useCallback,
  useState,
} from "react";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import { CardList } from "./CardList";
import { SelectAll, SelectRow } from "./SelectBox";
import { SortButton } from "./SortButton";
import styles from "./Table.module.css";
import { type Column, type ListProps, nextSort, type Sort } from "./tableTypes";

const GREY_ROWS = Array.from({ length: 10 }, (_, index) => index);

export interface TableProps<Row> extends ListProps<Row> {
  /**
   * What stands here without rows: why it is empty, and one next step. "No data" and "no match for
   * the filter" are two texts.
   */
  empty: ReactNode;
  /** New rows are on their way. The old ones stay until then. */
  isLoading?: boolean;
  /** With less room than this, in rem, each row is a card. A table with few columns needs less. */
  cardsBelow?: number;
}

/** A real table, or a CardList where it has no room. The caller sorts, selects and loads. */
export function Table<Row>({
  empty,
  isLoading = false,
  cardsBelow = 52,
  sorting,
  ...rest
}: TableProps<Row>): ReactElement {
  const text = useText();
  const { ref, isNarrow } = useIsNarrow(cardsBelow);
  const [hasSorted, setHasSorted] = useState(false);
  const list: ListProps<Row> = {
    ...rest,
    sorting: sorting && {
      sort: sorting.sort,
      onChange: (sort) => {
        setHasSorted(true);
        sorting.onChange(sort);
      },
    },
  };
  const sorted = hasSorted ? sortedBy(list) : undefined;
  let content: ReactNode = empty;
  if (list.rows.length > 0) {
    content = isNarrow ? <CardList {...list} /> : <Rows {...list} />;
  } else if (isLoading) {
    content = <GreyRows />;
  }
  return (
    <div ref={ref} className={styles["frame"]}>
      {/* Outside the busy part, because a screen reader can keep quiet about a busy one. */}
      <p aria-live="polite" className={styles["hidden"]}>
        {isLoading && text("list.loading")}
        {!isLoading &&
          sorted !== undefined &&
          text(`list.sorted_${sorted.direction}`, { column: sorted.label })}
      </p>
      <div aria-busy={isLoading}>{content}</div>
    </div>
  );
}

/** Measures the room of the table and not the window, because a table can stand in a side panel. */
function useIsNarrow(limit: number): {
  ref: (element: HTMLDivElement) => () => void;
  isNarrow: boolean;
} {
  const [isNarrow, setIsNarrow] = useState(false);
  const ref = useCallback(
    (element: HTMLDivElement) => {
      function measure(): void {
        const root = getComputedStyle(document.documentElement).fontSize;
        const width = element.clientWidth;
        // A hidden part has no width.
        if (width > 0) setIsNarrow(width < limit * Number.parseFloat(root));
      }
      measure();
      const observer = new ResizeObserver(measure);
      observer.observe(element);
      return () => {
        observer.disconnect();
      };
    },
    [limit],
  );
  return { ref, isNarrow };
}

function sortedBy<Row>({
  columns,
  sorting,
}: ListProps<Row>):
  { direction: Sort["direction"]; label: string } | undefined {
  const sort = sorting?.sort;
  const column = columns.find(({ id }) => id === sort?.columnId);
  if (sort === undefined || column === undefined) return undefined;
  return { direction: sort.direction, label: column.label };
}

function Rows<Row>(list: ListProps<Row>): ReactElement {
  const { caption, columns, rows, rowKey, selection } = list;
  const [title, ...others] = columns;
  return (
    <table className={styles["table"]}>
      <caption>
        <span className={styles["hidden"]}>{caption}</span>
      </caption>
      <thead>
        <tr>
          {selection !== undefined && (
            <td className={styles["narrow"]}>
              <SelectAll {...list} />
            </td>
          )}
          {columns.map((column) => (
            <Head key={column.id} column={column} sorting={list.sorting} />
          ))}
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => (
          <tr
            key={rowKey(row)}
            className={classes(
              selection?.keys.has(rowKey(row)) === true && styles["selected"],
            )}
          >
            {selection !== undefined && (
              <td className={styles["narrow"]}>
                <SelectRow row={row} list={list} />
              </td>
            )}
            <th scope="row">{title.cell(row)}</th>
            {others.map((column) => (
              <td key={column.id} className={styles[column.kind ?? "text"]}>
                {column.cell(row)}
              </td>
            ))}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function Head<Row>({
  column: { id, label, kind = "text", isSortable = false },
  sorting,
}: {
  column: Column<Row>;
  sorting: ListProps<Row>["sorting"];
}): ReactElement {
  if (sorting === undefined || !isSortable) {
    return (
      <th scope="col" className={styles[kind]}>
        {kind === "menu" ? (
          <span className={styles["hidden"]}>{label}</span>
        ) : (
          label
        )}
      </th>
    );
  }
  const { sort, onChange } = sorting;
  const direction = sort?.columnId === id ? sort.direction : undefined;
  return (
    <th scope="col" aria-sort={direction} className={styles[kind]}>
      <SortButton
        direction={direction}
        onPress={() => {
          onChange(nextSort(sort, id));
        }}
      >
        {label}
      </SortButton>
    </th>
  );
}

function GreyRows(): ReactElement {
  return (
    <div className={styles["greyRows"]} aria-hidden="true">
      {GREY_ROWS.map((row) => (
        <i key={row} />
      ))}
    </div>
  );
}
