import { useQuery } from "@tanstack/react-query";
import { type ReactElement, type ReactNode, useEffect, useRef } from "react";
import { Link as AriaLink } from "react-aria-components";
import { classes } from "../../design/classes";
import { Icon, type IconName } from "../../design/primitives/Icon";
import { IconButton } from "../../design/primitives/IconButton";
import { useText } from "../../i18n/useText";
import { FLAGS, isOn } from "../flags";
import { publicConfigQuery } from "../startQueries";
import styles from "./SettingsFrame.module.css";

interface Topic {
  pageId: string;
  path: string;
  textKey: string;
  icon: IconName;
}

/** Part 08, section 12, in the same order. */
const TOPICS: readonly Topic[] = [
  {
    pageId: "P22",
    path: "/settings",
    textKey: "settings.general",
    icon: "household",
  },
  {
    pageId: "P23",
    path: "/settings/keys",
    textKey: "page.keys.title",
    icon: "key",
  },
  {
    pageId: "P24",
    path: "/settings/sessions",
    textKey: "page.sessions.title",
    icon: "device",
  },
  {
    pageId: "P25",
    path: "/settings/ai",
    textKey: "page.ai.title",
    icon: "analyst",
  },
  {
    pageId: "P26",
    path: "/settings/export",
    textKey: "page.export.title",
    icon: "export",
  },
  {
    pageId: "P27",
    path: "/settings/account",
    textKey: "page.account.title",
    icon: "user",
  },
];

/** The part that a window shows when it has no room for all three. */
export type Pane = "list" | "main" | "side";

export interface SidePart {
  title: string;
  /** The name of the button that goes back to the middle part. */
  backLabel: string;
  children: ReactNode;
}

export interface SettingsFrameProps {
  pageId: string;
  title: string;
  shown: Pane;
  onShow: (pane: Pane) => void;
  /** Over the full width, above the heading. */
  notice?: ReactNode;
  side?: SidePart | undefined;
  /** The parts of the content have their own room at the edge. */
  isFlush?: boolean;
  children: ReactNode;
}

/** The focus was in a part that is gone now. A form in the new part may have taken it already. */
function isFocusLost(part: Element): boolean {
  const { activeElement } = document;
  if (part.contains(activeElement)) return false;
  return !(
    activeElement instanceof HTMLElement &&
    activeElement !== document.body &&
    activeElement.offsetParent !== null
  );
}

/** For a button that goes away after its work, so the focus does not get lost. */
export function focusShownHeading(): void {
  const panes = document.querySelector<HTMLElement>("[data-shown]");
  const shown = panes?.dataset["shown"] ?? "main";
  panes?.querySelector<HTMLElement>(`[data-pane="${shown}"] h2`)?.focus();
}

function Topics({
  pageId,
  onShow,
}: Pick<SettingsFrameProps, "pageId" | "onShow">): ReactElement {
  const text = useText();
  // The frame of the app asks for it. Until then, and while its flag is off, a page is not in the list.
  const { data } = useQuery({ ...publicConfigQuery, enabled: false });
  const features = data?.features ?? [];
  const topics = TOPICS.filter((topic) => isOn(topic.pageId, features, FLAGS));
  return (
    <ul>
      {topics.map((topic) => (
        <li key={topic.pageId}>
          <AriaLink
            href={topic.path}
            className={styles["topic"] ?? ""}
            {...(topic.pageId === pageId ? { "aria-current": "page" } : {})}
            // The page of the open topic does not change, so nothing else would show it on a phone.
            onPress={() => {
              if (topic.pageId === pageId) onShow("main");
            }}
          >
            <Icon name={topic.icon} />
            <span>{text(topic.textKey)}</span>
          </AriaLink>
        </li>
      ))}
    </ul>
  );
}

/**
 * The second navigation of the settings and one topic beside it. The CSS shows all parts, two of them or
 * one, by the room that is there.
 */
export function SettingsFrame({
  pageId,
  title,
  shown,
  onShow,
  notice,
  side,
  isFlush = false,
  children,
}: SettingsFrameProps): ReactElement {
  const text = useText();
  const panes = useRef<HTMLDivElement>(null);
  const before = useRef(shown);
  useEffect(() => {
    if (before.current === shown) return;
    before.current = shown;
    const part = panes.current?.querySelector(`[data-pane="${shown}"]`);
    if (part && isFocusLost(part)) part.querySelector("h2")?.focus();
  }, [shown]);

  return (
    <div className={styles["page"]}>
      <div className={styles["top"]}>
        {notice}
        <h1>{text("nav.settings")}</h1>
      </div>
      <div className={styles["room"]}>
        <div
          ref={panes}
          className={classes(
            styles["panes"],
            side !== undefined && styles["three"],
          )}
          data-shown={shown}
        >
          <nav
            aria-label={text("settings.topics")}
            className={styles["list"]}
            data-pane="list"
          >
            <header className={styles["bar"]}>
              <h2 tabIndex={-1}>{text("settings.topics")}</h2>
            </header>
            <Topics pageId={pageId} onShow={onShow} />
          </nav>
          <section
            aria-label={title}
            className={styles["main"]}
            data-pane="main"
          >
            <header className={styles["bar"]}>
              <span className={styles["toList"]}>
                <IconButton
                  icon="back"
                  label={text("settings.all")}
                  onPress={() => {
                    onShow("list");
                  }}
                />
              </span>
              <h2 tabIndex={-1}>{title}</h2>
            </header>
            <div className={isFlush ? undefined : styles["content"]}>
              {children}
            </div>
          </section>
          {side !== undefined && (
            <section
              aria-label={side.title}
              className={styles["side"]}
              data-pane="side"
            >
              <header className={styles["bar"]}>
                <span className={styles["toMain"]}>
                  <IconButton
                    icon="back"
                    label={side.backLabel}
                    onPress={() => {
                      onShow("main");
                    }}
                  />
                </span>
                <h2 tabIndex={-1}>{side.title}</h2>
              </header>
              {side.children}
            </section>
          )}
        </div>
      </div>
    </div>
  );
}
