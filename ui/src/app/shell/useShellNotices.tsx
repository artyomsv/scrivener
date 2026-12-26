import { useSyncExternalStore } from "react";
import type { LockScope } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { formatClock } from "../../i18n/format";
import { useText } from "../../i18n/useText";
import { useLockedPage } from "../../session/lockedPage";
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

/** The states that the app knows today. Each other kind comes with the function that knows it. */
export function useShellNotices(
  lockAgain: (scope: LockScope) => void,
): ShellNotice[] {
  const text = useText();
  const { failed } = useLockedPage();
  const online = useSyncExternalStore(onChange, isOnline);
  const notices: ShellNotice[] = [];
  if (failed !== undefined) {
    const { scope, openUntil } = failed;
    notices.push({
      kind: "lock_failed",
      tone: "danger",
      title: text("notice.lock_failed"),
      help:
        openUntil === undefined
          ? text("notice.lock_failed_help")
          : text("notice.lock_failed_until", { time: formatClock(openUntil) }),
      actions: (
        <Button
          size="small"
          onPress={() => {
            lockAgain(scope);
          }}
        >
          {text("action.try_again")}
        </Button>
      ),
    });
  }
  if (!online) {
    notices.push({
      kind: "no_connection",
      tone: "info",
      title: text("notice.no_connection"),
      help: text("notice.no_connection_help"),
    });
  }
  return notices;
}
