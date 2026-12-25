import type { ReactElement } from "react";
import { useText } from "../i18n/useText";
import styles from "./PageContent.module.css";

/** P01 */
export function StartPage(): ReactElement {
  const text = useText();
  return (
    <section className={styles["page"]}>
      <h1>{text("app.name")}</h1>
    </section>
  );
}
