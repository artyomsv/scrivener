import type { ReactElement } from "react";
import { useText } from "../../i18n/useText";
import styles from "./SelectBox.module.css";
import { type ListProps, toggleKeys } from "./tableTypes";

interface SelectBoxProps {
  /** The words of the box, only for a screen reader. */
  label: string;
  state: "on" | "off" | "some";
  onToggle: () => void;
}

/** Selects rows. It is a choice and no yes, so a ticked box is ink and not orange. */
function SelectBox({ label, state, onToggle }: SelectBoxProps): ReactElement {
  return (
    <label className={styles["area"]}>
      <input
        type="checkbox"
        aria-label={label}
        className={styles["box"]}
        checked={state === "on"}
        ref={(box) => {
          // HTML has no attribute for this state.
          if (box !== null) box.indeterminate = state === "some";
        }}
        onChange={onToggle}
      />
    </label>
  );
}

/** The box for all rows of this page. */
export function SelectAll<Row>({
  rows,
  rowKey,
  selection,
}: ListProps<Row>): ReactElement | null {
  const text = useText();
  if (selection === undefined) return null;
  const { keys, onChange } = selection;
  const shown = rows.map(rowKey);
  const count = shown.filter((key) => keys.has(key)).length;
  const some = count === 0 ? "off" : "some";
  return (
    <SelectBox
      label={text("list.select_all")}
      state={count === shown.length ? "on" : some}
      onToggle={() => {
        onChange(toggleKeys(keys, shown));
      }}
    />
  );
}

/** The box of one row. */
export function SelectRow<Row>({
  row,
  list: { rowKey, rowName, selection },
}: {
  row: Row;
  list: ListProps<Row>;
}): ReactElement | null {
  const text = useText();
  if (selection === undefined) return null;
  const { keys, onChange } = selection;
  const key = rowKey(row);
  return (
    <SelectBox
      label={text("list.select", { name: rowName(row) })}
      state={keys.has(key) ? "on" : "off"}
      onToggle={() => {
        onChange(toggleKeys(keys, [key]));
      }}
    />
  );
}
