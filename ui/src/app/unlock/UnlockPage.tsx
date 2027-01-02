import {
  type ReactElement,
  useCallback,
  useEffect,
  useRef,
  useState,
} from "react";
import { Navigate } from "react-router";
import { classes } from "../../design/classes";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { Link } from "../../design/primitives/Link";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useQuery } from "@tanstack/react-query";
import { useText } from "../../i18n/useText";
import { useLockedPage } from "../../session/lockedPage";
import { countUnsent, usePendingFiles } from "../../session/pendingFiles";
import { usePreparedExport } from "../../session/preparedExport";
import {
  dropLockReason,
  type LockReason,
  readLockReason,
} from "../../session/returnPath";
import { UnlockForm } from "../../session/UnlockForm";
import type { SecretKind } from "../../session/VaultCodeForm";
import { useLockDoubt } from "../lockDoubt";
import { HOME } from "../pages";
import { LOGOUT_PATH } from "../shell/navigation";
import { meQuery } from "../startQueries";
import { isDamaged, noticeOf, secondsToWait } from "./unlockFault";
import styles from "./UnlockPage.module.css";
import { useUnlock } from "./useUnlock";
import { useWaitFocus } from "./useWaitFocus";
import { WaitToUnlock } from "./WaitToUnlock";

const REASONS: Readonly<Record<LockReason, string>> = {
  IDLE: "unlock.locked_idle",
  USER_LOCK: "unlock.locked_by_user",
};

/** One square for each minute of the idle time. */
const MINUTES = Array.from({ length: 15 }, (_, minute) => minute);

function Reason(): ReactElement | null {
  const text = useText();
  const [stored] = useState(readLockReason);
  const { call } = useLockedPage();
  useEffect(() => {
    dropLockReason();
  }, [call]);
  // "You locked your vault." is true only after the answer. After a fault, the shell says what happened.
  if (call?.state === "FAILED") return null;
  if (call?.state === "RUNNING") {
    return <p className={styles["reason"]}>{text("unlock.locking")}</p>;
  }
  const reason = call?.state === "DONE" ? "USER_LOCK" : stored;
  if (reason === null) return null;
  return <p className={styles["reason"]}>{text(REASONS[reason])}</p>;
}

/** Only the number: a name of a file is content of the vault (part 08, page P05). */
function WaitingFiles(): ReactElement | null {
  const text = useText();
  const count = countUnsent(usePendingFiles());
  if (count === 0) return null;
  return (
    <p className={styles["reason"]}>{text("unlock.files_wait", { count })}</p>
  );
}

/** Only that there is one: no number and no size (part 08, page P26). */
function WaitingExport(): ReactElement | null {
  const text = useText();
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  if (usePreparedExport(me?.loginMark) === null) return null;
  return (
    <div className={styles["reason"]}>
      <p>{text("unlock.export_waits")}</p>
      <button type="button">Download: part 2</button>
    </div>
  );
}

const WORDS = {
  locking: "vault.locking_word",
  not_sure: "vault.not_sure",
} as const;

/** The big words above the heading. A person reads them first, so they must be true. */
function LockWord(): ReactElement {
  const text = useText();
  const doubt = useLockDoubt();
  return (
    <p className={styles["word"]}>
      <Icon name={doubt === undefined ? "lock" : "open"} size="large" />
      <span>
        {text(doubt === undefined ? "vault.locked_word" : WORDS[doubt])}
      </span>
    </p>
  );
}

function FaultNotice({
  fault,
  kind,
}: {
  fault: unknown;
  kind: SecretKind;
}): ReactElement {
  const { announce } = useAnnouncer();
  const { tone, title, help } = noticeOf(useText(), fault, kind);
  // The bar reads only "danger" itself, and here each notice answers a press.
  const spoken = tone === "danger" ? "" : `${title} ${help}`;
  useEffect(() => {
    if (spoken !== "") announce(spoken, "polite");
  }, [announce, spoken]);
  return (
    <div className={styles["notice"]}>
      <NoticeBar tone={tone} title={title}>
        {help}
      </NoticeBar>
    </div>
  );
}

function Foot(): ReactElement {
  const text = useText();
  return (
    <footer className={styles["foot"]}>
      <div className={styles["minutes"]} aria-hidden="true">
        {MINUTES.map((minute) => (
          <i key={minute} />
        ))}
      </div>
      <p>{text("unlock.idle_time")}</p>
      <p className={styles["links"]}>
        <Link href="/settings/account">{text("unlock.lost_all")}</Link>
        <Link href={LOGOUT_PATH}>{text("action.log_out")}</Link>
      </p>
    </footer>
  );
}

/** P03. */
export function UnlockPage({ appName }: { appName: string }): ReactElement {
  const text = useText();
  const heading = useRef<HTMLHeadingElement>(null);
  const main = useRef<HTMLDivElement>(null);
  const { isOpen, lastTry, start, opened, stopped } = useUnlock();
  const { number, fault, kind } = lastTry;
  const form = useRef<HTMLDivElement>(null);
  /** Undefined: the person did not choose, and the page starts with the vault code. */
  const [chosen, setChosen] = useState<SecretKind>();
  const way = chosen ?? "VAULT_CODE";
  const isKey = way === "RECOVERY_KEY";
  const wait = secondsToWait(fault);
  const isOff = isDamaged(fault);
  const hasNoField = isOff || wait !== undefined;

  // The field is gone, and the focus must not get lost.
  useEffect(() => {
    if (isOff) heading.current?.focus();
  }, [isOff]);
  useWaitFocus({
    part: "UNLOCK",
    isWaiting: wait !== undefined,
    heading,
    place: main,
  });
  // The button that the person pressed is gone.
  useEffect(() => {
    if (chosen === undefined) return;
    form.current
      ?.querySelector<HTMLInputElement>("input:not([readonly])")
      ?.focus();
  }, [chosen]);
  const endWait = useCallback(() => {
    stopped(null, kind);
  }, [stopped, kind]);

  // The guard takes the wanted page from there.
  if (isOpen) return <Navigate to={HOME} replace />;
  return (
    <div className={styles["page"]} data-theme="dark">
      <div ref={main} className={styles["main"]}>
        <LockWord />
        <h1 ref={heading} tabIndex={-1}>
          {text("unlock.title")}
        </h1>
        {!isKey && <Reason />}
        <WaitingFiles />
        <WaitingExport />
        {fault !== null && wait === undefined && (
          <FaultNotice key={number} fault={fault} kind={kind} />
        )}
        {wait !== undefined && <WaitToUnlock seconds={wait} onOver={endWait} />}
        {isOff && (
          <div className={styles["off"]}>
            <Button kind="primary" offReason={text("unlock.no_repair")}>
              {text("action.unlock")}
            </Button>
          </div>
        )}
        {!hasNoField && (
          <div
            ref={form}
            className={classes(styles["way"], isKey && styles["key"])}
          >
            {isKey && <p>{text("unlock.type_key")}</p>}
            <UnlockForm
              way={way}
              onWay={(next) => {
                // The last fault says nothing about the other key.
                start();
                setChosen(next);
              }}
              appName={appName}
              isPageStart={number === 0}
              onStarted={start}
              onOpened={opened}
              onStopped={stopped}
            />
          </div>
        )}
      </div>
      <Foot />
    </div>
  );
}
