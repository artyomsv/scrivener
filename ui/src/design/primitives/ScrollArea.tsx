import {
  type ReactElement,
  useCallback,
  useState,
  useSyncExternalStore,
} from "react";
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
  const [area, setArea] = useState<HTMLDivElement | null>(null);
  const watch = useCallback(
    (tell: () => void) => {
      const observer = new ResizeObserver(tell);
      if (area !== null) {
        for (const each of [area, ...area.children]) observer.observe(each);
      }
      return () => {
        observer.disconnect();
      };
    },
    [area],
  );
  const scrolls = useSyncExternalStore(
    watch,
    () => area !== null && area.scrollHeight > area.clientHeight,
  );
  return (
    <div
      ref={setArea}
      className={styles["area"]}
      {...(scrolls
        ? { tabIndex: 0, role: "group", "aria-labelledby": labelledBy }
        : {})}
    >
      {children}
    </div>
  );
}
