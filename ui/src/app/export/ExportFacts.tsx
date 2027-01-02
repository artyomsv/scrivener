import type { ReactElement } from "react";
import { Icon, type IconName } from "../../design/primitives/Icon";
import { useText } from "../../i18n/useText";
import styles from "./ExportPage.module.css";

/** notInside.test.ts compares it with the files of README.txt. */
export const INSIDE = [
  ["document", "export.in_files"],
  ["calculated", "export.in_table"],
  ["household", "export.in_vault"],
  ["compare", "export.in_newer"],
  ["activity", "export.in_log"],
  ["info", "export.in_readme"],
] as const satisfies readonly (readonly [IconName, string])[];

/**
 * In the order of README.txt in part 1 of each export (part 05, section 18.2), with one entry for each of
 * its points. notInside.test.ts compares both lists. An entry goes when the service exports it.
 */
export const NOT_INSIDE = [
  "export.not_text",
  "export.not_returns",
  "export.not_reading",
  "export.not_login",
] as const;

/** @param documents only before the list is made: later, the number of now can be another one */
export function Inside({ documents }: { documents?: number }): ReactElement {
  const text = useText();
  return (
    <ul className={styles["inside"]}>
      {INSIDE.map(([icon, key]) => (
        <li key={key}>
          <Icon name={icon} />
          <span>{text(key)}</span>
          {key === "export.in_table" && documents !== undefined && (
            <b>{text("export.documents", { count: documents })}</b>
          )}
        </li>
      ))}
    </ul>
  );
}

/** Nobody may delete an account because of an export that does not have everything. */
export function NotInside(): ReactElement {
  const text = useText();
  return (
    <>
      <ul className={styles["missing"]}>
        {NOT_INSIDE.map((key) => (
          <li key={key}>{text(key)}</li>
        ))}
      </ul>
      <p className={styles["write"]}>
        <strong>{text("export.write_down")}</strong>
      </p>
    </>
  );
}

/** Stands before the button, and beside the parts. */
export function NotEncrypted(): ReactElement {
  const text = useText();
  return (
    <div className={styles["warning"]}>
      <Icon name="open" size="large" />
      <p>
        <strong>{text("export.warning")}</strong> {text("export.warning_help")}
      </p>
    </div>
  );
}
