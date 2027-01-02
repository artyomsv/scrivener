import { type ReactElement, type ReactNode, useEffect } from "react";
import { Button } from "../../design/primitives/Button";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { NoticeBar, type NoticeTone } from "../../design/primitives/NoticeBar";
import { errorText } from "../../i18n/codeText";
import { useLanguage } from "../../i18n/useLanguage";
import { type TextFunction, useText } from "../../i18n/useText";
import { logInAgain } from "./freshLogin";
import type { Sent } from "./lostAnswer";
import type { Notice } from "./notices";
import styles from "./AccountPage.module.css";

interface Words {
  tone: NoticeTone;
  title: string;
  help: string;
}

function wordsOf(text: TextFunction, notice: Notice): Words {
  switch (notice.kind) {
    case "fresh_login":
      return {
        tone: "warning",
        title: text("account.fresh_login"),
        help: text("account.fresh_login_help"),
      };
    case "login_away":
      return {
        tone: "warning",
        title: text("account.login_away"),
        help: text("account.login_away_help"),
      };
    case "other_login":
      return {
        tone: "warning",
        title: text("account.other_login"),
        help: text("account.other_login_help"),
      };
    case "not_sent":
      return {
        tone: "danger",
        title: text("account.not_sent"),
        help: errorText(text, notice.fault).sentence,
      };
    case "still_there":
      return {
        tone: "warning",
        title: text("account.still_there"),
        help: text("account.still_there_help"),
      };
    case "unknown":
      return {
        tone: "warning",
        title: text("account.unknown"),
        help: text("account.unknown_help"),
      };
    case "cancelled":
      return {
        tone: "info",
        title: text("account.cancelled"),
        help: text("account.cancelled_help"),
      };
    case "too_late":
      return {
        tone: "warning",
        title: text("account.too_late"),
        help: text("account.too_late_help"),
      };
    case "not_cancelled":
      return {
        tone: "danger",
        title: text("account.not_cancelled"),
        help: errorText(text, notice.fault).sentence,
      };
    case "refused":
      return {
        tone: "danger",
        title: text("account.refused"),
        help: errorText(text, notice.fault).sentence,
      };
  }
}

export interface AccountNoticeProps {
  notice: Notice | null;
  /** Reads once more how this request ended. */
  onLook: (sent: Sent) => void;
  isLooking: boolean;
}

export function AccountNotice({
  notice,
  onLook,
  isLooking,
}: AccountNoticeProps): ReactElement | null {
  const text = useText();
  const language = useLanguage();
  const { announce } = useAnnouncer();
  const words = notice === null ? null : wordsOf(text, notice);
  // The notice bar itself reads out only a "danger".
  const spoken =
    words === null || words.tone === "danger"
      ? ""
      : `${words.title} ${words.help}`;
  useEffect(() => {
    if (spoken !== "") announce(spoken);
  }, [announce, spoken]);
  if (notice === null || words === null) return null;

  let actions: ReactNode;
  if (notice.kind === "fresh_login" || notice.kind === "login_away") {
    actions = (
      <Button
        size="small"
        onPress={() => {
          logInAgain(language);
        }}
      >
        {text("account.log_in_again")}
      </Button>
    );
  } else if (notice.kind === "unknown" || notice.kind === "still_there") {
    const { sent } = notice;
    actions = (
      <Button
        size="small"
        busy={isLooking}
        onPress={() => {
          onLook(sent);
        }}
      >
        {text("account.look_again")}
      </Button>
    );
  }
  return (
    <div className={styles["notice"]}>
      <NoticeBar
        tone={words.tone}
        title={words.title}
        {...(actions === undefined ? {} : { actions })}
      >
        {words.help}
      </NoticeBar>
    </div>
  );
}
