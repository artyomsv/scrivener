import { Trans } from "@lingui/react";
import { type ReactElement, useState } from "react";
import type { ApiError } from "../../api/apiError";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { WorkSquares } from "../../design/primitives/WorkSquares";
import { useText } from "../../i18n/useText";
import type { BrowserFunction } from "../../session/browserFunctions";
import { Screen } from "./Screen";
import styles from "./Screen.module.css";
import { type NextTry, useNextTry } from "./useNextTry";

// X1, X2, X3 and X6 of part 08, section 14.7: the app cannot start.

export interface TryAgainProps {
  /** Ends with the try. The screen goes away when the app has its answer. */
  onTryAgain: () => Promise<void>;
}

function TryAgain({ seconds, tryNow }: NextTry): ReactElement {
  const text = useText();
  return (
    <Button
      kind="primary"
      icon="reload"
      busy={seconds === null}
      onPress={tryNow}
    >
      {text("action.try_again")}
    </Button>
  );
}

/** Not in a live region: nobody wants to hear each second. */
function Countdown({
  seconds,
  id,
}: {
  seconds: number | null;
  /** The key of the text with the seconds. */
  id: string;
}): ReactElement {
  const text = useText();
  return (
    <p className={styles["wait"]}>
      <WorkSquares />
      <span>
        {seconds === null ? (
          text("screen.tries_now")
        ) : (
          <Trans id={id} values={{ seconds }} components={{ 0: <b /> }} />
        )}
      </span>
    </p>
  );
}

/** X1 */
export function NoConnectionScreen({
  onTryAgain,
}: TryAgainProps): ReactElement {
  const text = useText();
  const next = useNextTry(onTryAgain);
  return (
    <Screen
      title={text("screen.no_connection")}
      lead={text("screen.no_connection_lead")}
      actions={<TryAgain {...next} />}
    >
      <Countdown seconds={next.seconds} id="screen.no_connection_wait" />
    </Screen>
  );
}

/** X2 */
export function NotReadyScreen({
  onTryAgain,
  retryAfterSeconds,
}: TryAgainProps & {
  retryAfterSeconds?: number | undefined;
}): ReactElement {
  const text = useText();
  const next = useNextTry(onTryAgain, retryAfterSeconds);
  return (
    <Screen
      title={text("screen.not_ready")}
      lead={text("screen.not_ready_lead")}
      actions={<TryAgain {...next} />}
    >
      <Countdown seconds={next.seconds} id="screen.not_ready_wait" />
    </Screen>
  );
}

/** X3 */
export function NoLoginServiceScreen({
  onTryAgain,
}: TryAgainProps): ReactElement {
  const text = useText();
  const [isTrying, setTrying] = useState(false);

  function tryNow(): void {
    const end = (): void => {
      setTrying(false);
    };
    setTrying(true);
    onTryAgain().then(end, end);
  }

  return (
    <Screen
      title={text("error.login_service_unavailable")}
      lead={text("screen.no_login_service_lead")}
      actions={
        <Button kind="primary" icon="reload" busy={isTrying} onPress={tryNow}>
          {text("action.try_again")}
        </Button>
      }
    />
  );
}

/** X6 */
export function OldBrowserScreen({
  missing,
  onPrivacy,
}: {
  missing: readonly BrowserFunction[];
  /** Opens P31. */
  onPrivacy: () => void;
}): ReactElement {
  const text = useText();
  const words: Record<BrowserFunction, readonly [string, string]> = {
    encryption: [
      text("screen.missing_encryption"),
      text("screen.missing_encryption_why"),
    ],
    tabMessages: [
      text("screen.missing_tab_messages"),
      text("screen.missing_tab_messages_why"),
    ],
  };
  return (
    <Screen
      title={text("screen.old_browser")}
      lead={text("screen.old_browser_lead")}
      actions={
        <Button kind="primary" onPress={onPrivacy}>
          {text("screen.read_privacy")}
        </Button>
      }
    >
      <ul className={styles["missing"]}>
        {missing.map((each) => (
          <li key={each}>
            <Icon name="cross" />
            <span>
              <strong>{words[each][0]}</strong>
              {words[each][1]}
            </span>
          </li>
        ))}
      </ul>
      <p>{text("screen.old_browser_help")}</p>
    </Screen>
  );
}

const START_CODES = [
  "network",
  "service_unavailable",
  "login_service_unavailable",
];

/** False: another code, for which StartErrorScreen shows nothing. */
export function hasStartScreen({ code }: ApiError): boolean {
  return START_CODES.includes(code);
}

/** For the first call of the app. Null: another code, and then screen X4 comes. */
export function StartErrorScreen({
  error,
  onTryAgain,
}: TryAgainProps & { error: ApiError }): ReactElement | null {
  switch (error.code) {
    case "network":
      return <NoConnectionScreen onTryAgain={onTryAgain} />;
    case "service_unavailable":
      return (
        <NotReadyScreen
          onTryAgain={onTryAgain}
          retryAfterSeconds={error.retryAfterSeconds}
        />
      );
    case "login_service_unavailable":
      return <NoLoginServiceScreen onTryAgain={onTryAgain} />;
    default:
      return null;
  }
}
