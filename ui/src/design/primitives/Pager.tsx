import { type ReactElement, useId } from "react";
import { useText } from "../../i18n/useText";
import { Button } from "./Button";
import styles from "./Pager.module.css";
import { WorkSquares } from "./WorkSquares";

export interface PagerProps {
  /** The numbers of the "Page" of the API (part 03, section 4). */
  page: { total: number; offset: number; limit: number };
  /** How many there are, in words, for example "28 documents". */
  count?: string;
  /** The next page is on its way. */
  isLoading?: boolean;
  onChange: (offset: number) => void;
}

export function Pager({
  page: { total, offset, limit },
  count,
  isLoading = false,
  onChange,
}: PagerProps): ReactElement {
  const text = useText();
  const numberId = useId();
  const lastPage = Math.max(1, Math.ceil(total / limit));
  const page = Math.floor(offset / limit) + 1;
  // After a deletion the page can lie behind the last one. Then "Previous" goes to the last one.
  const previous = Math.max(
    0,
    Math.min(offset - limit, (lastPage - 1) * limit),
  );
  // "1 of 1" is visible and says why the button does nothing.
  const off = { offReasonId: numberId };
  return (
    <nav className={styles["pager"]} aria-label={text("list.pages")}>
      <Button
        size="small"
        icon="left"
        {...(offset <= 0 ? off : {})}
        onPress={() => {
          onChange(previous);
        }}
      >
        {text("list.previous")}
      </Button>
      <span id={numberId} aria-live="polite">
        {text("list.page_of", {
          page: String(page),
          pages: String(Math.max(page, lastPage)),
        })}
      </span>
      <Button
        size="small"
        iconAfter="right"
        {...(offset + limit >= total ? off : {})}
        onPress={() => {
          onChange(offset + limit);
        }}
      >
        {text("list.next")}
      </Button>
      {count !== undefined && <span className={styles["count"]}>{count}</span>}
      {isLoading && (
        <span className={styles["loading"]}>
          <WorkSquares />
          {text("notice.loading")}
        </span>
      )}
    </nav>
  );
}
