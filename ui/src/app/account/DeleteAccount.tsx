import { type ReactElement, type ReactNode, useEffect, useRef } from "react";
import type { PublicConfig } from "../../api/generated";
import { FreshCheckDialog } from "../freshCheck/FreshCheckDialog";
import { focusShownHeading } from "../settings/SettingsFrame";
import { AccountNotice } from "./AccountNotice";
import { ConfirmDeletion } from "./ConfirmDeletion";
import { hasExport } from "./exportOffer";
import type { Notice } from "./notices";
import { ReadyAccount } from "./ReadyAccount";
import { useAccountDeletion, type Way } from "./useAccountDeletion";

/** "NONE": also a vault whose set-up is not finished. */
export type Vault = "NONE" | "LOCKED" | "OPEN";

/** These say that the last opening of the form is over. */
const ENDS_FORM = ["other_login", "fresh_login", "still_there", "unknown"];

export interface DeleteAccountProps {
  config: PublicConfig;
  vault: Vault;
  way: Way;
  onWay: (way: Way) => void;
  /** The person types the word now. */
  isConfirming: boolean;
  onAsking: (isAsking: boolean) => void;
  notice: Notice | null;
  onNotice: (notice: Notice | null) => void;
}

/** The pressed button can be gone after a step, and the focus must not get lost. */
function useStepFocus(isConfirming: boolean, notice: Notice | null): void {
  const before = useRef({ isConfirming, notice });
  useEffect(() => {
    const old = before.current;
    before.current = { isConfirming, notice };
    const isNews = notice !== null && notice !== old.notice;
    if (isNews || isConfirming !== old.isConfirming) focusShownHeading();
  }, [isConfirming, notice]);
}

export function DeleteAccount({
  config,
  vault,
  way,
  onWay,
  isConfirming,
  onAsking,
  notice,
  onNotice,
}: DeleteAccountProps): ReactElement {
  const { asked, isBusy, isSending, press, look } = useAccountDeletion(
    (next) => {
      onNotice(next);
      if (next === null || !ENDS_FORM.includes(next.kind)) return;
      onAsking(false);
      if (next.kind === "fresh_login") onWay("LOGIN");
    },
  );
  useStepFocus(isConfirming, notice);

  function show(isAsking: boolean): void {
    onNotice(null);
    onAsking(isAsking);
  }

  let content: ReactNode = null;
  if (isConfirming) {
    content = (
      <ConfirmDeletion
        key={way}
        way={way}
        isBusy={isBusy}
        isAsked={asked?.isOpen === true}
        isSending={isSending}
        onDelete={(key) => {
          press(way, key);
        }}
        onKeep={() => {
          show(false);
        }}
      />
    );
    // While nobody knows if a deletion has started, the page offers no second one.
  } else if (notice?.kind !== "unknown") {
    content = (
      <ReadyAccount
        vault={vault}
        hasExport={hasExport(config.features)}
        way={way}
        onWay={onWay}
        onGoOn={() => {
          show(true);
        }}
      />
    );
  }
  return (
    <>
      <AccountNotice notice={notice} onLook={look} isLooking={isBusy} />
      {content}
      <FreshCheckDialog appName={config.appName} asked={asked} />
    </>
  );
}
