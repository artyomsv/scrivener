import { useQueryClient } from "@tanstack/react-query";
import { type ReactElement, useCallback, useState } from "react";
import type { LockScope } from "../../api/generated";
import type { VaultActions } from "../../design/domain/LockState";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { useText } from "../../i18n/useText";
import { lockNow } from "../lockNow";
import { LockEverywhere } from "./LockEverywhere";

export interface VaultWork {
  actions: VaultActions;
  lock: (scope: LockScope) => void;
  /** The dialog of "Lock everywhere". */
  question: ReactElement;
}

/** What the buttons of LockState do. "Stay open" comes with its call: until then it is not shown. */
export function useVaultActions(isOpen: boolean): VaultWork {
  const client = useQueryClient();
  const text = useText();
  const { announce } = useAnnouncer();
  const [isAsked, setAsked] = useState(false);
  const said = text("vault.locked");
  // Else the question comes back after the next unlock.
  if (isAsked && !isOpen) setAsked(false);

  const lock = useCallback(
    (scope: LockScope): void => {
      setAsked(false);
      lockNow(client, scope).then(
        () => {
          announce(said, "polite");
        },
        // useShellNotices says it.
        () => undefined,
      );
      // On a page that stays, the button is gone, and the focus must not get lost.
      if (document.activeElement === document.body) {
        document.getElementById("main")?.focus();
      }
    },
    [client, announce, said],
  );

  return {
    actions: {
      lockNow: () => {
        lock("THIS");
      },
      lockEverywhere: () => {
        setAsked(true);
      },
    },
    lock,
    question: (
      <LockEverywhere
        isOpen={isAsked}
        onClose={() => {
          setAsked(false);
        }}
        onLock={() => {
          lock("ALL");
        }}
      />
    ),
  };
}
