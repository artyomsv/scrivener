import { type QueryClient, useQueryClient } from "@tanstack/react-query";
import { type ReactElement, useEffect, useRef } from "react";
import { holdPolling } from "../../api/changes";
import { serverNow } from "../../api/serverClock";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import { holdFiles } from "../../session/pendingFiles";
import { UnlockForm } from "../../session/UnlockForm";
import { meQuery, publicConfigQuery } from "../startQueries";
import { holdActivity } from "../watchActivity";
import styles from "./UnlockAgain.module.css";
import type { UnlockAgainProps } from "./unlockAgainProps";
import { isDamaged, noticeOf, secondsToWait } from "./unlockFault";
import { useUnlock } from "./useUnlock";

const MINUTE_SECONDS = 60;

/** A new session that is so much shorter than L02 is not short because its answer was slow. */
const SLOW_ANSWER = 60_000;

/**
 * The total end of the new session, if the login ends it (part 01, section 10.3): then it is shorter than
 * L02. Undefined also when the page has not heard of the new session.
 */
function loginEndOf(client: QueryClient): string | undefined {
  const user = client.getQueryState(meQuery.queryKey);
  const config = client.getQueryData(publicConfigQuery.queryKey);
  const totalEnd = user?.data?.totalEndsAt;
  if (user?.isInvalidated !== false || totalEnd === undefined) return undefined;
  if (config === undefined) return undefined;
  const full = config.limits.totalSeconds * 1000 - SLOW_ANSWER;
  return Date.parse(totalEnd) - serverNow() < full ? totalEnd : undefined;
}

/**
 * Opens a new vault session while the page stays (part 08, section 14.1). It needs the texts "unlock". The
 * code is only in the field, so it goes away with the dialog.
 */
export function UnlockAgain({
  appName,
  formId,
  onState,
  onDone,
}: UnlockAgainProps): ReactElement {
  const client = useQueryClient();
  const text = useText();
  const notice = useRef<HTMLDivElement>(null);
  const goOn = useRef<() => void>(undefined);
  const { lastTry, start, opened, stopped } = useUnlock();
  const { number, fault, kind } = lastTry;
  const wait = secondsToWait(fault);
  const isOff = wait !== undefined || isDamaged(fault);

  // The field is gone, and the focus must not get lost.
  useEffect(() => {
    if (isOff) notice.current?.focus();
  }, [isOff]);

  const { title, help } =
    wait === undefined
      ? noticeOf(text, fault, kind)
      : {
          title: text("unlock.too_many"),
          help: text("unlock.too_many_help", {
            minutes: Math.max(1, Math.ceil(wait / MINUTE_SECONDS)),
          }),
        };
  return (
    <>
      {fault !== null && (
        <div ref={notice} tabIndex={-1} className={styles["notice"]}>
          {/* Each of them answers a press while the time runs, so all are read at once. */}
          <NoticeBar key={number} tone="danger" title={title}>
            {help}
          </NoticeBar>
        </div>
      )}
      {!isOff && (
        <UnlockForm
          // A recovery key in this field works too.
          way="VAULT_CODE"
          appName={appName}
          formId={formId}
          isPageStart={false}
          onStarted={() => {
            onState("BUSY");
            // A poll with the old cookie would say that the vault is locked, and the page would lose its input.
            // The same is true for an activity call and for a file that is on its way, also when Escape has closed
            // the warning in the meantime.
            const ends = [holdPolling(), holdActivity(), holdFiles()];
            goOn.current = () => {
              for (const end of ends) end();
            };
            start();
          }}
          // Both come also when the dialog is closed already: the call runs to its end.
          onOpened={() => {
            opened();
            goOn.current?.();
            // The question that "opened" has started. The dialog does not wait for a later end: at the end of
            // the login there is none.
            void client
              .invalidateQueries(
                { queryKey: meQuery.queryKey },
                { cancelRefetch: false },
              )
              .then(() => {
                onDone(loginEndOf(client));
              });
          }}
          onStopped={(next, sent) => {
            goOn.current?.();
            stopped(next, sent);
            const isOver = secondsToWait(next) !== undefined || isDamaged(next);
            onState(isOver ? "OFF" : "READY");
          }}
        />
      )}
    </>
  );
}
