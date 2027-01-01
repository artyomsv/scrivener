import { type ReactElement, useCallback, useState } from "react";
import styles from "./ScrollArea.module.css";

export interface ScrollAreaProps {
  /** The ID of the heading that names the content. */
  labelledBy: string;
  children: ReactElement;
}

/** One element that scrolls when it is too high. Then the keyboard can reach and scroll it too. */
export function ScrollArea({
  labelledBy,
  children,
}: ScrollAreaProps): ReactElement {
  const [scrolls, setScrolls] = useState(false);
  // A state and no useSyncExternalStore: that one makes React draw inside the message about a size, and with
  // it all that waits, for example the new height of a side panel after a turn of the phone. The browser
  // cannot deliver this second size any more and reports a "ResizeObserver loop".
  const watch = useCallback((area: HTMLDivElement) => {
    function measure(): void {
      setScrolls(area.scrollHeight > area.clientHeight);
    }
    measure();
    const observer = new ResizeObserver(measure);
    for (const each of [area, ...area.children]) observer.observe(each);
    return () => {
      observer.disconnect();
    };
  }, []);
  return (
    <div
      ref={watch}
      className={styles["area"]}
      {...(scrolls
        ? { tabIndex: 0, role: "group", "aria-labelledby": labelledBy }
        : {})}
    >
      {children}
    </div>
  );
}
