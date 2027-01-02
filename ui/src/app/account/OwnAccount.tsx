import { useQuery } from "@tanstack/react-query";
import { type ReactElement, type ReactNode, useState } from "react";
import { faultOf } from "../../design/forms/refusal";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { Skeleton } from "../../design/primitives/Skeleton";
import { useText } from "../../i18n/useText";
import type { NewLogin } from "../../session/returnPath";
import { type Pane, SettingsFrame } from "../settings/SettingsFrame";
import { publicConfigQuery } from "../startQueries";
import { AccountNotice } from "./AccountNotice";
import styles from "./AccountPage.module.css";
import { DeleteAccount, type Vault } from "./DeleteAccount";
import type { Notice } from "./notices";
import { TakeAlong } from "./ReadyAccount";
import type { Way } from "./useAccountDeletion";

const PAGE = "P27";
const FLAG = "account-deletion";

/** With the flag off. The page is there, because a planned deletion can be cancelled only here. */
function NoDeletion({
  vault,
  notice,
}: {
  vault: Vault;
  notice: Notice | null;
}): ReactElement {
  const text = useText();
  return (
    <>
      <AccountNotice
        notice={notice?.kind === "cancelled" ? notice : null}
        onLook={() => undefined}
        isLooking={false}
      />
      <div className={styles["ready"]}>
        <h3>{text("account.delete")}</h3>
        <p>{text("account.not_yet")}</p>
        {vault !== "NONE" && (
          <>
            <p>{text("account.not_yet_help")}</p>
            <TakeAlong />
          </>
        )}
      </div>
    </>
  );
}

/** What is missing before the page can show something, and how to ask for it again. */
export interface Missing {
  error: Error | null;
  onTryAgain: () => void;
}

export interface OwnAccountProps {
  appState: string;
  /** Null: the answer about the account is there. */
  missing: Missing | null;
  /** "ASKED": the person comes back from a new login. "AWAY": there was none. */
  newLogin: NewLogin | null;
  notice: Notice | null;
  onNotice: (notice: Notice | null) => void;
}

/** The account is not closing. The facts of the app say if it can be deleted here. */
export function OwnAccount({
  appState,
  missing,
  newLogin,
  notice,
  onNotice,
}: OwnAccountProps): ReactElement {
  const text = useText();
  const { data: config, error, refetch } = useQuery(publicConfigQuery);
  const [shown, onShow] = useState<Pane>("main");
  const [chosen, onWay] = useState<Way>(newLogin === null ? "KEY" : "LOGIN");
  const [isAsking, onAsking] = useState(newLogin === "ASKED");
  const vault: Vault =
    appState === "OPEN" || appState === "LOCKED" ? appState : "NONE";
  const way = vault === "NONE" ? "LOGIN" : chosen;

  const isOn = config?.features.includes(FLAG) === true;
  // A lock takes the way with the key away, and the typed word with it.
  const isConfirming =
    isOn &&
    missing === null &&
    isAsking &&
    (way === "LOGIN" || vault === "OPEN");

  const lacking =
    missing ??
    (config === undefined ? { error, onTryAgain: () => void refetch() } : null);
  let content: ReactNode;
  if (lacking !== null) {
    content =
      lacking.error === null ? (
        <Skeleton rows={9} />
      ) : (
        <ErrorPanel
          title={text("account.not_shown")}
          error={faultOf(lacking.error)}
          onTryAgain={lacking.onTryAgain}
        />
      );
  } else if (config === undefined || !isOn) {
    content = <NoDeletion vault={vault} notice={notice} />;
  } else {
    content = (
      <DeleteAccount
        config={config}
        vault={vault}
        way={way}
        onWay={onWay}
        isConfirming={isConfirming}
        onAsking={onAsking}
        notice={notice}
        onNotice={onNotice}
      />
    );
  }
  return (
    <SettingsFrame
      pageId={PAGE}
      title={text(isConfirming ? "account.delete" : "page.account.title")}
      shown={shown}
      onShow={onShow}
    >
      {content}
    </SettingsFrame>
  );
}
