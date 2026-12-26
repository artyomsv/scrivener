import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import type { VaultActions } from "../../design/domain/LockState";
import { keepLockReason } from "../../session/returnPath";
import { openPath } from "../browserPage";
import { lockNow } from "../lockNow";
import { UNLOCK_PATH } from "./navigation";

export interface VaultWork {
  actions: VaultActions;
  lock: () => void;
  /** The service did not lock the vault. */
  hasFailed: boolean;
}

/**
 * What the buttons of LockState do. "Stay open" and "Lock everywhere" come with their calls: until then
 * they are not shown.
 */
export function useVaultActions(): VaultWork {
  const client = useQueryClient();
  const [hasFailed, setFailed] = useState(false);

  function lock(): void {
    setFailed(false);
    lockNow(client).then(
      () => {
        keepLockReason("USER_LOCK");
        openPath(UNLOCK_PATH);
      },
      () => {
        setFailed(true);
      },
    );
  }

  return { actions: { lockNow: lock }, lock, hasFailed };
}
