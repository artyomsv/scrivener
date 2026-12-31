import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { ApiFault } from "../../api/apiError";
import { sendActivity } from "../sendActivity";
import { activitySignal } from "../watchActivity";

export interface StayFault {
  /** The same fault again is a new notice, so it is read aloud again. */
  number: number;
  /** False: the server answered with an error, so it is there. */
  isSilent: boolean;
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
export function useStayOpen(end: string | undefined): StayOpen {
  const client = useQueryClient();
  const [call, setCall] = useState<StayCall>({ state: "NONE" });
  const [count, setCount] = useState(0);
  const isMine = call.state !== "NONE" && call.end === end;

  async function run(from: string): Promise<void> {
    setCall({ state: "RUNNING", end: from });
    setCount(count + 1);
    try {
      await sendActivity(client, activitySignal(), false);
      setCall({ state: "NONE" });
    } catch (fault) {
      const isSilent = !(fault instanceof ApiFault) || fault.status === 0;
      setCall({
        state: "FAILED",
        end: from,
        fault: { number: count, isSilent },
      });
    }
  }

  return {
    isBusy: isMine && call.state === "RUNNING",
    fault: isMine && call.state === "FAILED" ? call.fault : undefined,
    start: () => {
      if (end === undefined || (isMine && call.state === "RUNNING")) return;
      void run(end);
    },
  };
}
