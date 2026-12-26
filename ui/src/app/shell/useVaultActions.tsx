import { useQueryClient } from "@tanstack/react-query";
import { type ReactElement, useCallback, useEffect, useState } from "react";
import type { VaultActions } from "../../design/domain/LockState";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { useText } from "../../i18n/useText";
import type { LockScope } from "../../session/lockedPage";
import { lockNow } from "../lockNow";
import { LockEverywhere } from "./LockEverywhere";

export interface VaultWork {
  actions: VaultActions;
  lock: (scope: LockScope) => void;
  /** The dialog of "Lock everywhere". */
  question: ReactElement;
}

function isShortcut(event: KeyboardEvent): boolean {
  const { ctrlKey, shiftKey, altKey, metaKey, key } = event;
  return (
    ctrlKey && shiftKey && !altKey && !metaKey && key.toLowerCase() === "l"
  );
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
      // useShellNotices says it.
      lockNow(client, scope).catch(() => undefined);
      announce(said, "polite");
      // On a page that stays, the button is gone, and the focus must not get lost.
      if (document.activeElement === document.body) {
        document.getElementById("main")?.focus();
      }
    },
    [client, announce, said],
  );

  useEffect(() => {
    if (!isOpen) return undefined;
    function press(event: KeyboardEvent): void {
      if (!isShortcut(event)) return;
      event.preventDefault();
      event.stopPropagation();
      lock("THIS");
    }
    // Before a field or a dialog can stop the key.
    window.addEventListener("keydown", press, { capture: true });
    return () => {
      window.removeEventListener("keydown", press, { capture: true });
    };
  }, [isOpen, lock]);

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
