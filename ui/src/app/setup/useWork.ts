import { useState } from "react";

export interface Work {
  isBusy: boolean;
  /** What the last call threw. */
  fault: unknown;
  run: (work: () => Promise<void>) => Promise<void>;
  forget: () => void;
}

/** One call after a press: the button is busy, and the page keeps what the call threw. */
export function useWork(): Work {
  const [isBusy, setBusy] = useState(false);
  const [fault, setFault] = useState<unknown>(null);
  return {
    isBusy,
    fault,
    run: async (work) => {
      setBusy(true);
      setFault(null);
      try {
        await work();
      } catch (error) {
        setFault(error);
      }
      setBusy(false);
    },
    forget: () => {
      setFault(null);
    },
  };
}
