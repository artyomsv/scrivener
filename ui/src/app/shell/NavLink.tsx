import type { ReactElement } from "react";
import { Link as AriaLink } from "react-aria-components";
import { Icon } from "../../design/primitives/Icon";
import { useText } from "../../i18n/useText";
import type { NavItem } from "./navigation";

export interface NavLinkProps {
  item: NavItem;
  className: string | undefined;
  /** A short text at the end, for example how many questions are open. */
  note?: string | undefined;
}

export function NavLink({ item, className, note }: NavLinkProps): ReactElement {
  const text = useText();
  return (
    <AriaLink
      href={item.href}
      className={className ?? ""}
      {...(item.isCurrent ? { "aria-current": "page" } : {})}
    >
      <Icon name={item.icon} />
      <span>{text(item.textKey)}</span>
      {note !== undefined && (
        <>
          {" "}
          <small>{note}</small>
        </>
      )}
    </AriaLink>
  );
}
