import { type ReactElement, type ReactNode, useState } from "react";
import { MissingValue } from "../../design/domain/MissingValue";
import type { ErrorTrace } from "../../design/errorTrace";
import { Button } from "../../design/primitives/Button";
import { Disclosure } from "../../design/primitives/Disclosure";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import { Screen } from "./Screen";
import styles from "./Screen.module.css";
import { useSupportFacts } from "./supportFacts";

// X4 and X5 of part 08, section 14.7, and the page that a route shows after an error (section 2.5).

function Fact({
  name,
  value,
}: {
  name: string;
  value: string | undefined;
}): ReactElement {
  return (
    <>
      <dt>{name}</dt>
      <dd>{value ?? <MissingValue />}</dd>
    </>
  );
}

function SupportDetails({ trace }: { trace: ErrorTrace }): ReactElement {
  const text = useText();
  const { version, lastError } = useSupportFacts();
  return (
    <div className={styles["details"]}>
      <Disclosure title={text("notice.details")}>
        <dl className={styles["facts"]}>
          <Fact name={text("support.page")} value={lastError?.pageId} />
          <Fact name={text("support.request")} value={trace.requestId} />
          <Fact name={text("support.version")} value={version} />
          <Fact name={text("support.error")} value={trace.name} />
        </dl>
      </Disclosure>
    </div>
  );
}

interface LockButton {
  button: ReactElement;
  /** Says that the lock did not work. */
  notice: ReactElement | false;
}

/** "Lock now" of a screen without the shell. Its work rejects if the server did not lock the vault. */
function useLockButton(onLock: () => Promise<void>): LockButton {
  const text = useText();
  const [lock, setLock] = useState<"idle" | "running" | "failed">("idle");

  function lockNow(): void {
    setLock("running");
    onLock().then(
      () => {
        setLock("idle");
      },
      () => {
        setLock("failed");
      },
    );
  }

  return {
    button: (
      <Button icon="lock" busy={lock === "running"} onPress={lockNow}>
        {text("action.lock_now")}
      </Button>
    ),
    notice: lock === "failed" && (
      <NoticeBar tone="danger" title={text("screen.lock_failed")}>
        {text("screen.lock_failed_help")}
      </NoticeBar>
    ),
  };
}

export interface ProgramErrorScreenProps {
  trace: ErrorTrace;
  onLoadAgain: () => void;
  /** Rejects if the server did not lock the vault. */
  onLock: () => Promise<void>;
}

/** X4 */
export function ProgramErrorScreen({
  trace,
  onLoadAgain,
  onLock,
}: ProgramErrorScreenProps): ReactElement {
  const text = useText();
  const { button, notice } = useLockButton(onLock);
  return (
    <Screen
      title={text("screen.program_error")}
      lead={text("screen.program_error_lead")}
      actions={
        <>
          <Button kind="primary" icon="reload" onPress={onLoadAgain}>
            {text("action.load_again")}
          </Button>
          {button}
        </>
      }
      details={<SupportDetails trace={trace} />}
    >
      {notice}
    </Screen>
  );
}

/** X5. Only a click loads the app again, because input that was not saved is lost then. */
export function NewVersionScreen({
  onLoadAgain,
  more,
  children,
}: {
  onLoadAgain: () => void;
  /** A second button. */
  more?: ReactNode;
  children?: ReactNode;
}): ReactElement {
  const text = useText();
  const [isLoading, setLoading] = useState(false);
  return (
    <Screen
      title={text("screen.new_version")}
      lead={text("screen.new_version_lead")}
      actions={
        <>
          <Button
            kind="primary"
            icon="reload"
            busy={isLoading}
            onPress={() => {
              setLoading(true);
              onLoadAgain();
            }}
          >
            {text("action.load_again")}
          </Button>
          {more}
        </>
      }
    >
      {children}
    </Screen>
  );
}

/** X5 for the file of the shell. The vault can be open, so this screen has "Lock now" too. */
export function MissingShellScreen({
  onLoadAgain,
  onLock,
}: Omit<ProgramErrorScreenProps, "trace">): ReactElement {
  const { button, notice } = useLockButton(onLock);
  return (
    <NewVersionScreen onLoadAgain={onLoadAgain} more={button}>
      {notice}
    </NewVersionScreen>
  );
}

/** One page has an error, and the shell around it still works. */
export function PageErrorScreen({
  onTryAgain,
  onHome,
}: {
  onTryAgain: () => void;
  onHome: () => void;
}): ReactElement {
  const text = useText();
  return (
    <Screen
      title={text("screen.page_failed")}
      lead={text("screen.page_failed_lead")}
      actions={
        <>
          <Button kind="primary" icon="reload" onPress={onTryAgain}>
            {text("action.try_again")}
          </Button>
          <Button icon="home" onPress={onHome}>
            {text("nav.home")}
          </Button>
        </>
      }
    />
  );
}
