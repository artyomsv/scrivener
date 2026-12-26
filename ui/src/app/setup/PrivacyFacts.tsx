import type { ReactElement } from "react";
import { Link } from "../../design/primitives/Link";
import { useText } from "../../i18n/useText";
import styles from "./SetupPage.module.css";

/** The keys are "setup.<name>" and "setup.<name>_text". */
const FACTS = ["stored", "where", "thief", "ai"];

/** Step 1: the short text about the data. It calls nothing. AppLayout has already looked for WebCrypto. */
export function PrivacyFacts(): ReactElement {
  const text = useText();
  return (
    <>
      <dl className={styles["facts"]}>
        {FACTS.map((fact) => (
          <div key={fact}>
            <dt>{text(`setup.${fact}`)}</dt>
            <dd>{text(`setup.${fact}_text`)}</dd>
          </div>
        ))}
      </dl>
      <p>
        <Link href="/privacy">{text("setup.full_privacy")}</Link>
      </p>
    </>
  );
}
