import type { ReactElement } from "react";
import { Link as AriaLink } from "react-aria-components";
import { classes } from "../../design/classes";
import { useText } from "../../i18n/useText";
import styles from "./Logo.module.css";

export interface LogoProps {
  /** Where the logo leads. Without it, the logo is no link. */
  href?: `/${string}`;
  /** Beside the navigation: only the symbol where the window has no place for the name. */
  narrow?: boolean;
  /** On the welcome page. */
  large?: boolean;
}

/** The symbol of design/brand/logo-symbol.svg. The name is text, because the product name can change. */
export function Logo({
  href,
  narrow = false,
  large = false,
}: LogoProps): ReactElement {
  const text = useText();
  const name = text("app.name");
  const drawing = (
    <>
      <svg viewBox="0 0 96 96" className={styles["symbol"]} aria-hidden="true">
        <path className={styles["field"]} d="M0 0H56V40H96V96H0Z" />
        <path className={styles["source"]} d="M64 0H96V32H64Z" />
      </svg>
      <span className={styles["name"]}>{name}</span>
    </>
  );
  const className = classes(
    styles["logo"],
    narrow && styles["narrow"],
    large && styles["large"],
  );
  if (href === undefined) return <span className={className}>{drawing}</span>;
  return (
    <AriaLink
      href={href}
      className={className}
      aria-label={text("nav.logo", { name })}
    >
      {drawing}
    </AriaLink>
  );
}
