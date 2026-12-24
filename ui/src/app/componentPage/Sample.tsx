import { type ReactElement, type ReactNode, useId } from "react";
import styles from "./ComponentPage.module.css";

export interface SampleProps {
  title: string;
  children: ReactNode;
}

/** One part of the component page. The browser test finds it by its title. */
export function Sample({ title, children }: SampleProps): ReactElement {
  const id = useId();
  return (
    <section className={styles["sample"]} aria-labelledby={id}>
      <h2 id={id}>{title}</h2>
      {children}
    </section>
  );
}
