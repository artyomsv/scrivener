import type { ReactElement } from "react";
import { Link } from "../../design/primitives/Link";
import { useText } from "../../i18n/useText";
import { HOME } from "../pages";
import { Logo } from "./Logo";
import styles from "./PublicHeader.module.css";
import { useLanguageSwitch } from "./useLanguageSwitch";

/** Above the pages for everybody and the error screens. It needs no router and no answer of the service. */
export function PublicHeader(): ReactElement {
  const text = useText();
  const { buttons, problem } = useLanguageSwitch();
  return (
    <header className={styles["header"]}>
      <Logo href={HOME} />
      <div className={styles["controls"]}>
        <Link href="/privacy">{text("page.privacy.title")}</Link>
        {buttons}
      </div>
      {/* Not in the controls: they would move away under the finger. */}
      {problem}
    </header>
  );
}

/** As long as the app does not know where the user goes. */
export function StartHeader(): ReactElement {
  return (
    <header className={styles["header"]}>
      <Logo />
    </header>
  );
}

/** P01: the page itself has the login, and its footer has the rest. */
export function WelcomeHeader(): ReactElement {
  return (
    <header className={styles["header"]}>
      <Logo large />
    </header>
  );
}
