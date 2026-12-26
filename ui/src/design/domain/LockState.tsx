import type { ReactElement } from "react";
import { Button as AriaButton, Link as AriaLink } from "react-aria-components";
import { formatClock } from "../../i18n/format";
import { type TextFunction, useText } from "../../i18n/useText";
import { classes } from "../classes";
import { Button } from "../primitives/Button";
import { ButtonLink } from "../primitives/ButtonLink";
import { Icon } from "../primitives/Icon";
import { IconButton } from "../primitives/IconButton";
import { Menu, type MenuEntry, type MenuGroup } from "../primitives/Menu";
import styles from "./LockState.module.css";

export interface VaultTimes {
  /** Full minutes until the nearer end. */
  minutesLeft: number;
  /** UTC. The vault locks then if the user does nothing. */
  idleEnd: string;
  /** UTC. The vault locks then in any case. */
  totalEnd: string;
}

/** "locking": the call runs. "not_sure": it failed. */
export type LockDoubt = "locking" | "not_sure";

export type LockView =
  /** Without a path there is nothing that the user can unlock now. */
  | {
      state: "locked";
      unlockPath?: `/${string}` | undefined;
      /** The page is empty, but the server has not said that the vault is locked. */
      doubt?: LockDoubt | undefined;
    }
  /** Without the times, only the word is shown. */
  | { state: "open"; times?: VaultTimes | undefined };

/** What a button does. A button without its work is not shown. */
export interface VaultActions {
  stayOpen?: (() => void) | undefined;
  lockNow?: (() => void) | undefined;
  lockEverywhere?: (() => void) | undefined;
}

export interface LockStateProps {
  vault: LockView;
  actions: VaultActions;
  logoutPath: `/${string}`;
  /** "box" is for the side of a wide window, "chip" for a phone and a tablet. */
  look: "box" | "chip";
}

/** L03: from here on the vault locks soon. */
const SOON_MINUTES = 2;
/** One square for each minute of the idle time. */
const SQUARES = Array.from({ length: 15 }, (_, minute) => minute);

function isSoon(times: VaultTimes | undefined): boolean {
  return times !== undefined && times.minutesLeft <= SOON_MINUTES;
}

function menuOf(
  text: TextFunction,
  times: VaultTimes | undefined,
  { stayOpen, lockNow, lockEverywhere }: VaultActions,
  logoutPath: `/${string}`,
): MenuGroup[] {
  const entries: MenuEntry[] = [];
  function add(label: string, icon: "open" | "lock", work?: () => void): void {
    if (work !== undefined) entries.push({ label, icon, onAction: work });
  }
  add(text("action.stay_open"), "open", stayOpen);
  add(text("action.lock_now"), "lock", lockNow);
  add(text("action.lock_everywhere"), "lock", lockEverywhere);
  const logout: MenuEntry = {
    label: text("action.log_out"),
    icon: "export",
    href: logoutPath,
  };
  if (entries.length === 0) return [{ entries: [logout] }];
  if (times === undefined) return [{ entries }, { entries: [logout] }];
  const title = text("vault.ends", {
    idle: formatClock(times.idleEnd),
    total: formatClock(times.totalEnd),
  });
  return [{ title, entries }, { entries: [logout] }];
}

function endText(
  text: TextFunction,
  { minutesLeft, idleEnd, totalEnd }: VaultTimes,
): string {
  const isIdle = Date.parse(idleEnd) < Date.parse(totalEnd);
  return text(isIdle ? "vault.locks_in" : "vault.ends_in", {
    minutes: minutesLeft,
  });
}

const LOCKED_WORDS = {
  locked: ["vault.locked", "vault.locked_help", "vault.locked_word"],
  locking: ["vault.locking", "vault.locking_help", "vault.locking_word"],
  not_sure: ["vault.not_sure", "vault.not_sure_help", "vault.not_sure_word"],
} as const;

interface LockedProps {
  unlockPath: `/${string}` | undefined;
  doubt: LockDoubt | undefined;
}

function LockedBox({ unlockPath, doubt }: LockedProps): ReactElement {
  const text = useText();
  const [title, help] = LOCKED_WORDS[doubt ?? "locked"];
  return (
    <div className={classes(styles["box"], styles["locked"])}>
      <Icon name={doubt === undefined ? "lock" : "open"} />
      <div>
        <strong>{text(title)}</strong>
        <p>{text(help)}</p>
      </div>
      {unlockPath !== undefined && (
        <div className={styles["buttons"]}>
          <ButtonLink href={unlockPath}>{text("action.unlock")}</ButtonLink>
        </div>
      )}
    </div>
  );
}

interface OpenProps {
  times: VaultTimes | undefined;
  actions: VaultActions;
  logoutPath: `/${string}`;
}

function OpenBox({ times, actions, logoutPath }: OpenProps): ReactElement {
  const text = useText();
  const soon = isSoon(times);
  const { stayOpen, lockNow } = actions;
  return (
    <div className={classes(styles["box"], styles[soon ? "soon" : "open"])}>
      <Icon name="open" />
      <div>
        <strong>{text("vault.open")}</strong>
        {times !== undefined && <p>{endText(text, times)}</p>}
      </div>
      <div className={styles["buttons"]}>
        {soon && stayOpen !== undefined && (
          <Button kind="primary" size="small" onPress={stayOpen}>
            {text("action.stay_open")}
          </Button>
        )}
        {lockNow !== undefined && (
          <Button size="small" onPress={lockNow}>
            {text("action.lock_now")}
          </Button>
        )}
        <Menu
          label={text("vault.menu")}
          groups={menuOf(text, times, actions, logoutPath)}
        />
      </div>
      {times !== undefined && (
        <div className={styles["minutes"]} aria-hidden="true">
          {SQUARES.map((minute) => (
            <i
              key={minute}
              className={
                minute < times.minutesLeft ? styles["full"] : undefined
              }
            />
          ))}
        </div>
      )}
    </div>
  );
}

function LockedChip({ unlockPath, doubt }: LockedProps): ReactElement {
  const text = useText();
  const [, , word] = LOCKED_WORDS[doubt ?? "locked"];
  const className = classes(styles["chip"], styles["locked"]);
  const words = (
    <>
      <Icon name={doubt === undefined ? "lock" : "open"} />
      <span>{text(word)}</span>
    </>
  );
  if (unlockPath === undefined) {
    return <span className={className}>{words}</span>;
  }
  return (
    <AriaLink href={unlockPath} className={className}>
      {words}
    </AriaLink>
  );
}

function OpenChip({ times, actions, logoutPath }: OpenProps): ReactElement {
  const text = useText();
  const { lockNow } = actions;
  const words =
    times === undefined
      ? text("vault.open_word")
      : text("vault.open_minutes", { minutes: times.minutesLeft });
  return (
    <>
      <Menu
        label={text("vault.menu")}
        groups={menuOf(text, times, actions, logoutPath)}
        trigger={
          <AriaButton
            aria-label={`${text("vault.title")}: ${words}`}
            className={classes(
              styles["chip"],
              styles[isSoon(times) ? "soon" : "open"],
            )}
          >
            <Icon name="open" />
            <span>{words}</span>
          </AriaButton>
        }
      />
      {lockNow !== undefined && (
        <IconButton
          icon="lock"
          label={text("action.lock_now")}
          onPress={lockNow}
        />
      )}
    </>
  );
}

/**
 * Says with a word if the vault is open. It counts nothing itself: the minutes come from the service, and
 * they are not announced (part 08, section 6.2).
 */
export function LockState({
  vault,
  actions,
  logoutPath,
  look,
}: LockStateProps): ReactElement {
  if (vault.state === "locked") {
    const Locked = look === "box" ? LockedBox : LockedChip;
    return <Locked unlockPath={vault.unlockPath} doubt={vault.doubt} />;
  }
  const Open = look === "box" ? OpenBox : OpenChip;
  return <Open times={vault.times} actions={actions} logoutPath={logoutPath} />;
}
