import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  type ReactElement,
  type ReactNode,
  useEffect,
  useId,
  useRef,
  useState,
} from "react";
import { Navigate } from "react-router";
import { ApiFault } from "../api/apiError";
import { holdPolling } from "../api/changes";
import { Button } from "../design/primitives/Button";
import { ButtonLink } from "../design/primitives/ButtonLink";
import { NoticeBar } from "../design/primitives/NoticeBar";
import { useLanguage } from "../i18n/useLanguage";
import { useText } from "../i18n/useText";
import {
  dropDeletionEnd,
  dropStartReason,
  keepNewLogin,
  readDeletionEnd,
  readNewLogin,
  readStartReason,
  type DeletionEnd,
  type StartReason,
} from "../session/returnPath";
import { whenStaying } from "../session/leaving";
import { HOME } from "./pages";
import { StartArt } from "./StartArt";
import styles from "./StartPage.module.css";
import { meQuery } from "./startQueries";

function isLoginServiceDown(error: Error | null): boolean {
  return (
    error instanceof ApiFault && error.code === "login_service_unavailable"
  );
}

/** "DELETION_UNKNOWN": the app asked for a deletion, got no answer, and then the login ended. */
type Told = StartReason | "DELETION_UNKNOWN";

/** At the end of a login, a deletion that this tab knows of says more than the reason. */
function toldOf(
  reason: StartReason | null,
  deletion: DeletionEnd | null,
): Told | null {
  if (deletion === null || reason === "LOGGED_OUT") return reason;
  if (deletion === "RUNS" || reason === "ACCOUNT_DELETED") {
    return "ACCOUNT_DELETED";
  }
  return "DELETION_UNKNOWN";
}

function ReasonNotice({ reason }: { reason: Told }): ReactElement {
  const text = useText();
  switch (reason) {
    case "LOGIN_ENDED":
      return (
        <NoticeBar tone="info" title={text("page.welcome.login_ended")}>
          {text("page.welcome.log_in_again")}
        </NoticeBar>
      );
    case "LOGGED_OUT":
      return <NoticeBar tone="info" title={text("page.welcome.logged_out")} />;
    case "ACCOUNT_DELETED":
      return (
        <NoticeBar tone="info" title={text("page.welcome.account_deleted")} />
      );
    case "DELETION_UNKNOWN":
      return (
        <NoticeBar tone="warning" title={text("page.welcome.deletion_unknown")}>
          {text("page.welcome.deletion_unknown_help")}
        </NoticeBar>
      );
  }
}

/** The sentences are those of architecture.md, section 4.2, word by word. The page promises nothing else. */
function Promises(): ReactElement {
  const text = useText();
  return (
    <ul className={styles["promises"]}>
      <li>
        <h2>{text("page.welcome.about_copies")}</h2>
        <p>{text("promise.copy")}</p>
      </li>
      <li>
        <h2>{text("page.welcome.about_keys")}</h2>
        <p>{text("promise.no_key")}</p>
      </li>
      <li>
        <h2>{text("page.welcome.about_session")}</h2>
        <p>{text("promise.session")}</p>
      </li>
    </ul>
  );
}

/** What the page knows about the user and the login service. It waits for nothing. */
function useStart() {
  const client = useQueryClient();
  const { data: user, error, refetch } = useQuery(meQuery);
  const [isTrying, setTrying] = useState(false);
  const [stored] = useState(readStartReason);
  const [deletion] = useState(readDeletionEnd);
  useEffect(
    () =>
      whenStaying(client, () => {
        dropStartReason();
        dropDeletionEnd();
      }),
    [client],
  );
  // The logout of another tab can still run, and until its end the service names a user. A poll that starts
  // after this end can get an error.
  useEffect(
    () => (stored === "LOGIN_ENDED" ? holdPolling() : undefined),
    [stored],
  );

  const isAnonymous = user?.appState === "ANONYMOUS";
  // A login that ended is known from the code of the service. The other two are only what the user
  // wanted, so they are true only when the service sees no login any more.
  const told = toldOf(stored, deletion);
  const reason = stored === "LOGIN_ENDED" || isAnonymous ? told : null;
  // A new try deletes the error of the query.
  const isDown = isTrying || (user === undefined && isLoginServiceDown(error));
  // The logout could not reach the login service. This stays true when the service is back.
  const [isStillOpen, setStillOpen] = useState(false);
  if (isDown && stored === "LOGGED_OUT" && !isStillOpen) setStillOpen(true);
  // After "Your login ended." the page stays: a service that says both would send the user around.
  const isLoggedIn =
    user !== undefined && !isAnonymous && stored !== "LOGIN_ENDED";
  // A new login ends on the home page. Here, the login service was away, and the page of the account says it.
  useEffect(() => {
    if (isLoggedIn && readNewLogin() !== null) keepNewLogin("AWAY");
  }, [isLoggedIn]);
  return {
    reason,
    /** The page of the account says "deleted" only after the service has closed the account. */
    deletion:
      told === "ACCOUNT_DELETED" || told === "DELETION_UNKNOWN" ? told : null,
    isStillOpen,
    isLoggedIn,
    isTrying,
    isDown,
    /** True: the login service answers again. */
    tryAgain: async (): Promise<boolean> => {
      setTrying(true);
      const next = await refetch();
      setTrying(false);
      return !isLoginServiceDown(next.error);
    },
  };
}

/** P01. The page is static, and "Log in" works before any answer is there. */
export function StartPage(): ReactElement {
  const text = useText();
  const language = useLanguage();
  const noticeId = useId();
  const heading = useRef<HTMLHeadingElement>(null);
  const {
    reason,
    deletion,
    isStillOpen,
    isLoggedIn,
    isTrying,
    isDown,
    tryAgain,
  } = useStart();

  function tryNow(): void {
    void tryAgain().then((isBack) => {
      // The button goes away, and the focus must not get lost.
      if (isBack) heading.current?.focus();
    });
  }

  // The home page takes the return path, and there the guard decides again.
  if (isLoggedIn) return <Navigate to={HOME} replace />;

  let notice: ReactNode = null;
  if (isStillOpen) {
    notice = (
      <NoticeBar
        tone={isDown ? "danger" : "warning"}
        title={text("page.welcome.logged_out_here")}
      >
        {text("page.welcome.login_still_open")}
      </NoticeBar>
    );
  } else if (isDown && deletion !== null) {
    // Here, "Your documents are not affected." would not be true.
    notice = (
      <NoticeBar
        tone="danger"
        title={text(
          deletion === "ACCOUNT_DELETED"
            ? "page.welcome.account_deleted"
            : "page.welcome.deletion_unknown",
        )}
      >
        {text("error.login_service_unavailable")}
      </NoticeBar>
    );
  } else if (isDown) {
    notice = (
      <NoticeBar tone="danger" title={text("error.login_service_unavailable")}>
        {text("page.welcome.documents_safe")}
      </NoticeBar>
    );
  } else if (reason !== null) {
    notice = <ReasonNotice reason={reason} />;
  }
  return (
    <div className={styles["page"]}>
      <section className={styles["start"]}>
        {/* A screen reader reads the message together with the heading, which gets the focus. */}
        <h1
          ref={heading}
          tabIndex={-1}
          {...(notice === null ? {} : { "aria-describedby": noticeId })}
        >
          {text("page.welcome.sentence")}
        </h1>
        {notice !== null && (
          <div id={noticeId} className={styles["notice"]}>
            {notice}
          </div>
        )}
        <div className={styles["action"]}>
          {isDown ? (
            <Button kind="primary" busy={isTrying} onPress={tryNow}>
              {text("action.try_again")}
            </Button>
          ) : (
            <ButtonLink
              kind="primary"
              href={`/api/auth/login?ui_locales=${language}`}
              // A page that is being left still keeps it, for a welcome page that now never comes.
              onPress={dropStartReason}
            >
              {text("action.log_in")}
            </ButtonLink>
          )}
          <p>{text("page.welcome.account_note")}</p>
        </div>
      </section>
      <StartArt />
      <Promises />
    </div>
  );
}
