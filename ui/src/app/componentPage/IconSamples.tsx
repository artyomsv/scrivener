import type { ReactElement } from "react";
import { Icon, type IconName } from "../../design/primitives/Icon";
import { ICON_SHAPES } from "../../design/primitives/iconShapes";
import styles from "./ComponentPage.module.css";

const NAMES = Object.keys(ICON_SHAPES) as IconName[];

export function IconSamples(): ReactElement {
  return (
    <>
      <ul className={styles["icons"]}>
        {NAMES.map((name) => (
          <li key={name}>
            <Icon name={name} />
            {name}
          </li>
        ))}
      </ul>
      <div className={styles["row"]}>
        <Icon name="lock" size="small" label="small" />
        <Icon name="lock" label="normal" />
        <Icon name="lock" size="large" label="large" />
      </div>
    </>
  );
}
