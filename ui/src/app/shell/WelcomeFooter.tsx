import { useQuery } from "@tanstack/react-query";
import type { ReactElement } from "react";
import { Link } from "../../design/primitives/Link";
import { useText } from "../../i18n/useText";
import { publicConfigQuery } from "../startQueries";
import { LanguageSwitch } from "./LanguageSwitch";
import { ThemeSwitch } from "./ThemeSwitch";
import styles from "./WelcomeFooter.module.css";

/** Below P01. Without an answer of the service there is no version. */
export function WelcomeFooter(): ReactElement {
  const text = useText();
  const version = useQuery(publicConfigQuery).data?.version ?? "";
  return (
    <footer className={styles["footer"]}>
      <LanguageSwitch />
      <ThemeSwitch />
      <Link href="/privacy">{text("page.privacy.title")}</Link>
      {version !== "" && (
        <p className={styles["version"]}>
          {text("page.welcome.version", { version })}
        </p>
      )}
    </footer>
  );
}
