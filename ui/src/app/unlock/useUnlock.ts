import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useCallback, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { READS } from "../../api/queryKeys";
import { endPageLock } from "../../session/lockedPage";
import { tellTabs } from "../../session/tabMessages";
import { meQuery } from "../startQueries";
import { useHold } from "../useHold";

/** One try to open the vault. The number makes the same notice new, so it is read aloud again. */
interface Try {
  number: number;
  fault: unknown;
}

export interface Unlock {
  isOpen: boolean;
  lastTry: Try;
  start: () => void;
  opened: () => void;
  stopped: (fault: unknown) => void;
}

/** What P03 knows about the vault. It never gets the code. */
export function useUnlock(): Unlock {
  const client = useQueryClient();
  const { data: user } = useQuery(meQuery);
  const hold = useHold();
  const [lastTry, setLastTry] = useState<Try>({ number: 0, fault: null });

  const askAgain = useCallback(() => {
    void client.invalidateQueries({ queryKey: READS["/api/me"] });
  }, [client]);

  const stopped = useCallback(
    (fault: unknown) => {
      setLastTry(({ number }) => ({ number: number + 1, fault }));
      // The vault is in another state than this page thinks.
      if (fault instanceof ApiFault && fault.code === "state_conflict") {
        askAgain();
      }
    },
    [askAgain],
  );
  return {
    isOpen: user !== undefined && hold(user).appState === "OPEN",
    lastTry,
    start: () => {
      setLastTry(({ number }) => ({ number, fault: null }));
    },
    opened: () => {
      endPageLock();
      // The guard decides with the same answer, so the page waits for it.
      askAgain();
      tellTabs("opened");
    },
    stopped,
  };
}
