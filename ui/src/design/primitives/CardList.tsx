import type { ReactElement } from "react";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import styles from "./CardList.module.css";
import { SelectAll, SelectRow } from "./SelectBox";
import { SortButton } from "./SortButton";
import { type Column, type ListProps, nextSort } from "./tableTypes";

/** The rows of a table as cards, for a phone. Table shows it by itself when there is no room. */
export function CardList<Row>(list: ListProps<Row>): ReactElement {
  const { caption, columns, rows, rowKey, selection, sorting } = list;
  const [title, ...others] = columns;
  const menu = others.find(({ kind }) => kind === "menu");
  const values = others.filter(
    (column) => column !== menu && column.isOnlyInTable !== true,
  );
  const hasHead =
    selection !== undefined ||
    (sorting !== undefined && columns.some((column) => column.isSortable));
  return (
    <>
      {hasHead && (
        <div className={styles["head"]}>
          <SelectAll {...list} />
          <SortLine {...list} />
        </div>
      )}
      <ul aria-label={caption}>
        {rows.map((row) => (
          <li
            key={rowKey(row)}
            className={classes(
              styles["card"],
              selection?.keys.has(rowKey(row)) === true && styles["selected"],
            )}
          >
            <SelectRow row={row} list={list} />
            <div className={styles["title"]}>{title.cell(row)}</div>
            {menu !== undefined && (
              <div className={styles["menu"]}>{menu.cell(row)}</div>
            )}
            {values.length > 0 && <Values row={row} columns={values} />}
          </li>
        ))}
      </ul>
    </>
  );
}

function Values<Row>({
  row,
  columns,
}: {
  row: Row;
  columns: readonly Column<Row>[];
}): ReactElement {
  return (
    <dl className={styles["values"]}>
      {columns.map(({ id, label, cell }) => (
        <div key={id}>
          <dt>{label}</dt>
          <dd>{cell(row)}</dd>
        </div>
      ))}
    </dl>
  );
}

/** Cards have no head with columns, so the sort stands above them. */
function SortLine<Row>({
  columns,
  sorting,
}: ListProps<Row>): ReactElement | null {
  const text = useText();
  const sortable = columns.filter((column) => column.isSortable);
  if (sorting === undefined || sortable.length === 0) return null;
  const { sort, onChange } = sorting;
  return (
    <div className={styles["sort"]}>
      <span>{text("list.sort_by")}</span>
      {sortable.map(({ id, label }) => {
        const direction = sort?.columnId === id ? sort.direction : undefined;
        return (
          <SortButton
            key={id}
            direction={direction}
            directionLabel={
              direction === undefined ? undefined : text(`list.${direction}`)
            }
            onPress={() => {
              onChange(nextSort(sort, id));
            }}
          >
            {label}
          </SortButton>
        );
      })}
    </div>
  );
}
