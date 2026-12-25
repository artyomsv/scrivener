import { type ReactElement, type ReactNode, useEffect, useRef } from "react";
import { EmptyField } from "../../design/primitives/EmptyField";
import { useText } from "../../i18n/useText";
import styles from "./Screen.module.css";

export interface ScreenProps {
  title: string;
  /** The name of the page in the title of the window, if it is not the heading. */
  pageTitle?: string;
  /** What this means for the data, or what to do. */
  lead: string;
  /** Stands between the lead and the buttons. */
  children?: ReactNode;
  actions: ReactNode;
  details?: ReactNode;
}

/** Takes the place of a page, inside the shell or in a ScreenFrame. It never shows content. */
export function Screen({
  title,
  pageTitle = title,
  lead,
  children,
  actions,
  details,
}: ScreenProps): ReactElement {
  const text = useText();
  const heading = useRef<HTMLHeadingElement>(null);
  // As at each change of the page (part 08, section 2.3). A screen reader then reads the heading.
  useEffect(() => {
    heading.current?.focus();
  }, []);
  return (
    <section className={styles["screen"]}>
      <title>{`${pageTitle} - ${text("app.name")}`}</title>
      <div className={styles["art"]}>
        <EmptyField large />
      </div>
      <div className={styles["message"]}>
        <h1 ref={heading} tabIndex={-1}>
          {title}
        </h1>
        <p className={styles["lead"]}>{lead}</p>
        {children}
        <div className={styles["actions"]}>{actions}</div>
        {details}
      </div>
    </section>
  );
}
