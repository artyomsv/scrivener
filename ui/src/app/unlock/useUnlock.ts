import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { READS } from "../../api/queryKeys";
import { onTabMessage, tellTabs } from "../../session/tabMessages";
import { meQuery } from "../startQueries";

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
  const [lastTry, setLastTry] = useState<Try>({ number: 0, fault: null });

  const askAgain = useCallback(() => {
    void client.invalidateQueries({ queryKey: READS["/api/me"] });
  }, [client]);
  // The cookie belongs to the browser, so an unlock in another tab opens this one too.
  useEffect(() => onTabMessage("opened", askAgain), [askAgain]);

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
    isOpen: user?.appState === "OPEN",
    lastTry,
    start: () => {
      setLastTry(({ number }) => ({ number, fault: null }));
    },
    opened: () => {
      // The service has said it. The new read brings the rest, for example the end times.
      client.setQueryData(meQuery.queryKey, (me) =>
        me === undefined ? me : { ...me, appState: "OPEN" as const },
      );
      askAgain();
      tellTabs("opened");
    },
    stopped,
  };
}
