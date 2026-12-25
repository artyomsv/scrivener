import { useSyncExternalStore } from "react";
import { Button } from "../../design/primitives/Button";
import { useText } from "../../i18n/useText";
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
  lockFailed: boolean,
  lockAgain: () => void,
): ShellNotice[] {
  const text = useText();
  const online = useSyncExternalStore(onChange, isOnline);
  const notices: ShellNotice[] = [];
  if (lockFailed) {
    notices.push({
      kind: "lock_failed",
      tone: "danger",
      title: text("screen.lock_failed"),
      help: text("screen.lock_failed_help"),
      actions: (
        <Button size="small" onPress={lockAgain}>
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
