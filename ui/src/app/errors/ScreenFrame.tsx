import type { ReactElement, ReactNode } from "react";
import { useText } from "../../i18n/useText";
import styles from "./Screen.module.css";

/** The page around an error screen that has no shell. */
export function ScreenFrame({
  children,
}: {
  children: ReactNode;
}): ReactElement {
  const text = useText();
  return (
    <div className={styles["frame"]}>
      <header>{text("app.name")}</header>
      <main>{children}</main>
    </div>
  );
}
