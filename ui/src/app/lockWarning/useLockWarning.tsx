import { useQueryClient } from "@tanstack/react-query";
import { type ComponentType, type ReactElement, useId, useState } from "react";
import type { VaultActions } from "../../design/domain/LockState";
import { isSoon, type VaultTimes } from "../../design/domain/vaultEnd";
import { Button } from "../../design/primitives/Button";
import { formatClock } from "../../i18n/format";
import { loadTexts } from "../../i18n/switchLanguage";
import { useText } from "../../i18n/useText";
import type { ShellParts } from "../shell/loadShell";
import type { ShellNotice } from "../shell/shellNotice";
import { publicConfigQuery } from "../startQueries";
import type { UnlockAgainProps } from "../unlock/unlockAgainProps";
import type { UnlockStep } from "./LockWarning";
import { useStayOpen } from "./useStayOpen";

interface Loaded {
  Form: ComponentType<UnlockAgainProps>;
  appName: string;
}

/** Each value belongs to one end time. With another end, it says nothing more. */
interface Of<Value> {
  end: string | undefined;
  value: Value;
}

const NO_UNLOCK: UnlockStep = { state: "NONE" };

export interface LockWarningWork {
  actions: Pick<VaultActions, "stayOpen" | "unlockAgain">;
  notices: ShellNotice[];
  dialog: ReactElement | false;
}

/** The warning before the end of the vault, and the ways to a later end. */
export function useLockWarning(
  times: VaultTimes | undefined,
  lockNow: () => void,
  Warning: ShellParts["LockWarning"] | undefined,
): LockWarningWork {
  const client = useQueryClient();
  const text = useText();
  const formId = useId();
  const end = times?.idleEnd;
  const stay = useStayOpen(times);
  const [closed, setClosed] = useState<Of<number>>();
  const [step, setStep] = useState<Of<UnlockStep>>();
  const [loaded, setLoaded] = useState<Loaded>();
  // The total end of a session that the login ends. A new unlock would get the same end.
  const [loginEnd, setLoginEnd] = useState<string>();
  const isLoginEnd = times !== undefined && times.totalEnd === loginEnd;
  const unlock = step?.end === end ? (step?.value ?? NO_UNLOCK) : NO_UNLOCK;

  // Closed at 2 minutes, it comes again at 1 minute. Closed at 1 minute, it stays away.
  const isClosed =
    closed !== undefined &&
    closed.end === end &&
    times !== undefined &&
    times.minutesLeft >= closed.value;
  const isAsked = unlock.state !== "NONE";
  const isOpen =
    times !== undefined && (isAsked || (isSoon(times) && !isClosed));

  /** Not with a lazy page: a missing file would take the page away, and the input with it. */
  async function unlockAgain(): Promise<void> {
    setStep({ end, value: { state: "LOADING" } });
    // Escape in the meantime wins.
    const next = (value: UnlockStep): void => {
      setStep((now) =>
        now?.end === end && now?.value.state === "LOADING"
          ? { end, value }
          : now,
      );
    };
    try {
      const [{ UnlockAgain }, { appName }] = await Promise.all([
        import("../unlock/UnlockAgain"),
        client.query(publicConfigQuery),
        loadTexts(["unlock"]),
      ]);
      setLoaded({ Form: UnlockAgain, appName });
      next({ state: "FORM", form: "READY" });
    } catch {
      next({ state: "MISSING" });
    }
  }

  function close(): void {
    setStep(undefined);
    if (times !== undefined) setClosed({ end, value: times.minutesLeft });
  }

  const startUnlock = (): void => {
    void unlockAgain();
  };
  const notices: ShellNotice[] = [];
  if (stay.fault !== undefined && !isOpen) {
    notices.push({
      kind: "stay_failed",
      tone: "danger",
      title: text(
        stay.fault.isSilent ? "warning.stay_silent" : "warning.stay_failed",
      ),
      help: text("warning.stay_help", {
        time: formatClock(stay.fault.openUntil),
      }),
      actions: (
        <Button size="small" onPress={stay.start}>
          {text("action.try_again")}
        </Button>
      ),
    });
  }
  return {
    actions: {
      stayOpen: stay.start,
      unlockAgain: isLoginEnd ? undefined : startUnlock,
    },
    notices,
    dialog: Warning !== undefined && (
      <Warning
        times={times}
        isOpen={isOpen}
        isLoginEnd={isLoginEnd}
        stay={stay}
        unlock={unlock}
        onUnlock={startUnlock}
        onLock={lockNow}
        onClose={close}
        formId={formId}
        form={
          loaded !== undefined && (
            <loaded.Form
              appName={loaded.appName}
              formId={formId}
              onState={(form) => {
                setStep((now) =>
                  now?.end === end && now?.value.state === "FORM"
                    ? { end, value: { state: "FORM", form } }
                    : now,
                );
              }}
              onDone={(newLoginEnd) => {
                setLoginEnd(newLoginEnd);
                // The form of a later press stays.
                setStep((now) =>
                  now?.value.state === "FORM" && now.value.form === "BUSY"
                    ? undefined
                    : now,
                );
              }}
            />
          )
        }
      />
    ),
  };
}
