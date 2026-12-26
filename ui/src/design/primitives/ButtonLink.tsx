import type { ReactElement } from "react";
import { Link as AriaLink, type PressEvent } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Button.module.css";
import type { ButtonKind } from "./Button";

export interface ButtonLinkProps {
  /** A path of the app. */
  href: `/${string}`;
  /** The words of the link. They say where it goes. */
  children: string;
  kind?: Exclude<ButtonKind, "danger">;
  /** Also for a new tab: the event has the keys. With the keyboard it comes when the key goes up. */
  onPress?: (event: PressEvent) => void;
}

/** Looks like a button, but it opens a page. So it is a link, also for a screen reader. */
export function ButtonLink({
  href,
  children,
  kind = "secondary",
  onPress,
}: ButtonLinkProps): ReactElement {
  return (
    <AriaLink
      href={href}
      {...(onPress === undefined ? {} : { onPress })}
      className={classes(styles["button"], styles["link"], styles[kind])}
    >
      {children}
    </AriaLink>
  );
}
