import type { ReactElement } from "react";
import {
  Menu as AriaMenu,
  Header,
  MenuItem,
  MenuSection,
  MenuTrigger,
  Popover,
} from "react-aria-components";
import { classes } from "../classes";
import { Button } from "./Button";
import { Icon, type IconName } from "./Icon";
import { IconButton } from "./IconButton";
import styles from "./Menu.module.css";

interface MenuEntryBase {
  label: string;
  icon?: IconName;
  /** For an entry that deletes something. */
  danger?: boolean;
}

interface MenuLink extends MenuEntryBase {
  href: `/${string}` | `#${string}`;
}

interface MenuAction extends MenuEntryBase {
  onAction: () => void;
}

export type MenuEntry = MenuLink | MenuAction;

export interface MenuGroup {
  title?: string;
  entries: readonly MenuEntry[];
}

export interface MenuProps {
  /** The name of the menu. */
  label: string;
  /** Between two groups there is a line. */
  groups: readonly MenuGroup[];
  /** "icon" shows only an icon, with the name in its tooltip. */
  look?: "icon" | "text";
  icon?: IconName;
  /** A button of React Aria that opens the menu, in place of the two looks. */
  trigger?: ReactElement;
}

function MenuEntryRow({ entry }: { entry: MenuEntry }): ReactElement {
  const { label, icon, danger = false } = entry;
  return (
    <MenuItem
      className={classes(styles["entry"], danger && styles["danger"])}
      textValue={label}
      {...("href" in entry
        ? { href: entry.href }
        : { onAction: entry.onAction })}
    >
      {icon !== undefined && <Icon name={icon} />}
      <span>{label}</span>
    </MenuItem>
  );
}

export function Menu({
  label,
  groups,
  look = "icon",
  icon = "more",
  trigger,
}: MenuProps): ReactElement {
  return (
    <MenuTrigger>
      {trigger ??
        (look === "icon" ? (
          <IconButton icon={icon} label={label} />
        ) : (
          <Button size="small" iconAfter="down">
            {label}
          </Button>
        ))}
      <Popover
        className={styles["popover"] ?? ""}
        placement="bottom end"
        offset={4}
        // Over a dialog too, because a dialog can have a menu.
        style={{ zIndex: "var(--z-dialog)" }}
      >
        <AriaMenu className={styles["menu"] ?? ""}>
          {groups.map(({ title, entries }, index) => (
            <MenuSection
              // The groups of a menu do not change their order.
              key={index}
              id={`group-${String(index)}`}
              className={styles["group"] ?? ""}
            >
              {title !== undefined && (
                <Header className={styles["title"]}>{title}</Header>
              )}
              {entries.map((entry) => (
                <MenuEntryRow key={entry.label} entry={entry} />
              ))}
            </MenuSection>
          ))}
        </AriaMenu>
      </Popover>
    </MenuTrigger>
  );
}
