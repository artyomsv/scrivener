import { useEffect, useState, useSyncExternalStore } from "react";
import type { LockScope } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { formatClock } from "../../i18n/format";
import { type TextFunction, useText } from "../../i18n/useText";
import { connection, onConnection, pollNow } from "../../api/changes";
import type { LockDoubt } from "../../design/domain/LockState";
import { type FailedLock, useLockedPage } from "../../session/lockedPage";
import type { ShellNotice } from "./shellNotice";

function onChange(listener: () => void): () => void {
  window.addEventListener("online", listener);
  window.addEventListener("offline", listener);
  return () => {
    window.removeEventListener("online", listener);
    window.removeEventListener("offline", listener);
  };
}

function isOnline(): boolean {
  return navigator.onLine;
}

/** The answer of GET /api/me normally ends a doubt before that. */
const DOUBT_AFTER_MS = 1000;

/** True if it is so for some time. A bar for a short moment is read aloud, and then it is wrong. */
function useStays(isSo: boolean): boolean {
  const [hasStayed, setHasStayed] = useState(false);
  useEffect(() => {
    if (!isSo) return undefined;
    const timer = setTimeout(() => {
      setHasStayed(true);
    }, DOUBT_AFTER_MS);
    return () => {
      clearTimeout(timer);
      setHasStayed(false);
    };
  }, [isSo]);
  return isSo && hasStayed;
}

function helpOf(text: TextFunction, { scope, openUntil }: FailedLock): string {
  // The time of this session says nothing about another device.
  if (scope === "ALL") return text("notice.lock_failed_all");
  return openUntil === undefined
    ? text("notice.lock_failed_help")
    : text("notice.lock_failed_until", { time: formatClock(openUntil) });
}

/** The states that the app knows today. Each other kind comes with the function that knows it. */
export function useShellNotices(
  lockAgain: (scope: LockScope) => void,
  doubt?: LockDoubt,
): ShellNotice[] {
  const text = useText();
  const { call } = useLockedPage();
  const online = useSyncExternalStore(onChange, isOnline);
  const { isLost, hasError, lastGood } = useSyncExternalStore(
    onConnection,
    connection,
  );
  // This tab has not called: another one has locked, or the end time is over.
  const isDoubtful = useStays(call === undefined && doubt === "not_sure");
  const tryAgain = (work: () => void) => (
    <Button size="small" onPress={work}>
      {text("action.try_again")}
    </Button>
  );
  const notices: ShellNotice[] = [];
  if (call?.state === "FAILED") {
    const { scope, isSilent } = call;
    notices.push({
      kind: "lock_failed",
      tone: "danger",
      title: text(isSilent ? "notice.lock_failed" : "notice.lock_failed_error"),
      help: helpOf(text, call),
      actions: tryAgain(() => {
        lockAgain(scope);
      }),
    });
  }
  if (isDoubtful) {
    notices.push({
      kind: "lock_failed",
      tone: "danger",
      title: text("vault.not_sure"),
      help: text("vault.not_sure_help"),
      actions: tryAgain(() => {
        lockAgain("THIS");
      }),
    });
  }
  if (!online || isLost) {
    notices.push({
      kind: "no_connection",
      tone: "info",
      title: text(
        online && hasError ? "notice.no_new_data" : "notice.no_connection",
      ),
      help:
        lastGood === undefined
          ? text("notice.no_connection_help")
          : text("notice.no_connection_since", {
              time: formatClock(new Date(lastGood).toISOString()),
            }),
      actions: tryAgain(pollNow),
    });
  }
  return notices;
}
