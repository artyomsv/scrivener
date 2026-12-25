import {
  type MouseEvent,
  type ReactElement,
  type ReactNode,
  useRef,
} from "react";
import { classes } from "../../design/classes";
import { useText } from "../../i18n/useText";
import styles from "./Frame.module.css";

export interface FrameProps {
  /** "side" has the navigation beside the page on a wide window. */
  look?: "plain" | "side";
  header: ReactNode;
  /** One line above the page. */
  notice?: ReactNode;
  children: ReactNode;
  /** Stands after the page, for example a footer. */
  after?: ReactNode;
}

/**
 * The skip link, a header and the page. Each page has it, so the first Tab is always the skip link. The
 * elements are the same for each look, so a change of the frame does not start the page again.
 */
export function Frame({
  look = "plain",
  header,
  notice,
  children,
  after,
}: FrameProps): ReactElement {
  const text = useText();
  const main = useRef<HTMLElement>(null);

  function skip(event: MouseEvent): void {
    // Without the jump of the browser, the address and the history stay as they are.
    event.preventDefault();
    main.current?.focus();
  }

  return (
    <div
      className={classes(styles["frame"], look === "side" && styles["side"])}
    >
      <a className={styles["skip"]} href="#main" onClick={skip}>
        {text("nav.skip_to_content")}
      </a>
      {header}
      <main ref={main} id="main" tabIndex={-1} className={styles["main"]}>
        {notice}
        <div className={styles["content"]}>{children}</div>
      </main>
      {after}
    </div>
  );
}
