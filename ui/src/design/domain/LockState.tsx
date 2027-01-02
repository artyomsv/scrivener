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
import { endText, isIdleEnd, isSoon, type VaultTimes } from "./vaultEnd";

/** "locking": the call runs. "not_sure": it failed. */
export type LockDoubt = "locking" | "not_sure";

export type LockView =
  /** Without a path there is nothing that the user can unlock now. */
  | {
      state: "locked";
      unlockPath?: `/${string}` | undefined;
      /** The account waits for its deletion, so no key opens a vault. */
      isClosing?: boolean | undefined;
      /** The page is empty, but the server has not said that the vault is locked. */
      doubt?: LockDoubt | undefined;
    }
  /** Without the times, only the word is shown. */
  | { state: "open"; times?: VaultTimes | undefined };

/** What a button does. A button without its work is not shown. */
export interface VaultActions {
  stayOpen?: (() => void) | undefined;
  /** In the place of "stayOpen" when the total time ends first. */
  unlockAgain?: (() => void) | undefined;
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

/** One square for each minute of the idle time. */
const SQUARES = Array.from({ length: 15 }, (_, minute) => minute);

interface MoreTime {
  label: string;
  work: (() => void) | undefined;
  /** The words are too long for a place beside "Lock now". */
  isLong: boolean;
}

/** When the total time ends first, "Stay open" cannot help. */
function moreTimeOf(
  text: TextFunction,
  times: VaultTimes | undefined,
  { stayOpen, unlockAgain }: VaultActions,
): MoreTime {
  return times === undefined || isIdleEnd(times)
    ? { label: text("action.stay_open"), work: stayOpen, isLong: false }
    : { label: text("action.unlock_again"), work: unlockAgain, isLong: true };
}

function menuOf(
  text: TextFunction,
  times: VaultTimes | undefined,
  actions: VaultActions,
  logoutPath: `/${string}`,
): MenuGroup[] {
  const { lockNow, lockEverywhere } = actions;
  const more = moreTimeOf(text, times, actions);
  const entries: MenuEntry[] = [];
  function add(label: string, icon: "open" | "lock", work?: () => void): void {
    if (work !== undefined) entries.push({ label, icon, onAction: work });
  }
  add(more.label, "open", more.work);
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
    // The nearer end counts, also when an idle end just before the total end cannot move any more.
    total: formatClock(isIdleEnd(times) ? times.totalEnd : times.idleEnd),
  });
  return [{ title, entries }, { entries: [logout] }];
}

const LOCKED_WORDS = {
  locked: ["vault.locked", "vault.locked_help", "vault.locked_word"],
  locking: ["vault.locking", "vault.locking_help", "vault.locking_word"],
  not_sure: ["vault.not_sure", "vault.not_sure_help", "vault.not_sure_word"],
} as const;

interface LockedProps {
  unlockPath: `/${string}` | undefined;
  isClosing: boolean;
  doubt: LockDoubt | undefined;
}

function LockedBox({
  unlockPath,
  isClosing,
  doubt,
}: LockedProps): ReactElement {
  const text = useText();
  const [title, help] = LOCKED_WORDS[doubt ?? "locked"];
  return (
    <div className={classes(styles["box"], styles["locked"])}>
      <Icon name={doubt === undefined ? "lock" : "open"} />
      <div>
        <strong>{text(title)}</strong>
        <p>{text(isClosing ? "vault.closing_help" : help)}</p>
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
  const { lockNow } = actions;
  const more = moreTimeOf(text, times, actions);
  return (
    <div className={classes(styles["box"], styles[soon ? "soon" : "open"])}>
      <Icon name="open" />
      <div>
        <strong>{text("vault.open")}</strong>
        {times !== undefined && <p>{endText(text, times)}</p>}
      </div>
      <div className={styles["buttons"]}>
        {soon && more.work !== undefined && (
          <div className={styles[more.isLong ? "row" : "part"]}>
            <Button kind="primary" size="small" onPress={more.work}>
              {more.label}
            </Button>
          </div>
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

function LockedChip({
  unlockPath,
  doubt,
}: Omit<LockedProps, "isClosing">): ReactElement {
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
    return (
      <Locked
        unlockPath={vault.unlockPath}
        isClosing={vault.isClosing === true}
        doubt={vault.doubt}
      />
    );
  }
  const Open = look === "box" ? OpenBox : OpenChip;
  return <Open times={vault.times} actions={actions} logoutPath={logoutPath} />;
}
