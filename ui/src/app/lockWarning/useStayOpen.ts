import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { ApiFault } from "../../api/apiError";
import type { VaultTimes } from "../../design/domain/vaultEnd";
import { isStopped } from "../../design/forms/refusal";
import { openUntil } from "../lockNow";
import { sendActivity } from "../sendActivity";
import { activitySignal } from "../watchActivity";

export interface StayFault {
  /** The same fault again is a new notice, so it is read aloud again. */
  number: number;
  /** False: the server answered with an error, so it is there. */
  isSilent: boolean;
  /** UTC. The service can have moved the end before the fault, also before an answer with an error. */
  openUntil: string;
}

type StayCall =
  | { state: "NONE" }
  | { state: "RUNNING"; end: string }
  | { state: "FAILED"; end: string; fault: StayFault };

export interface StayOpen {
  isBusy: boolean;
  fault: StayFault | undefined;
  start: () => void;
}

/** "Stay open". What it says is only true for the end time of the press. */
export function useStayOpen(times: VaultTimes | undefined): StayOpen {
  const client = useQueryClient();
  const [call, setCall] = useState<StayCall>({ state: "NONE" });
  const [count, setCount] = useState(0);
  const end = times?.idleEnd;
  const isMine = call.state !== "NONE" && call.end === end;

  async function run({ idleEnd: from, totalEnd }: VaultTimes): Promise<void> {
    setCall({ state: "RUNNING", end: from });
    setCount(count + 1);
    try {
      await sendActivity(client, activitySignal());
      setCall({ state: "NONE" });
    } catch (fault) {
      // A call that changes the session has stopped this one (holdActivity). The server is not away.
      if (isStopped(fault)) {
        setCall({ state: "NONE" });
        return;
      }
      const isSilent = !(fault instanceof ApiFault) || fault.status === 0;
      setCall({
        state: "FAILED",
        end: from,
        fault: {
          number: count,
          isSilent,
          openUntil: openUntil(client, totalEnd),
        },
      });
    }
  }

  return {
    isBusy: isMine && call.state === "RUNNING",
    fault: isMine && call.state === "FAILED" ? call.fault : undefined,
    start: () => {
      if (times === undefined || (isMine && call.state === "RUNNING")) return;
      void run(times);
    },
  };
}
