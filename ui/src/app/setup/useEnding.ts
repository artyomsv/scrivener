import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";
import { HOME } from "../pages";
import { meQuery } from "../startQueries";
import { useWork } from "./useWork";

export interface Ending {
  /** Where the paper is. Only the person reads it, and nothing sends it. */
  place: string;
  setPlace: (place: string) => void;
  isUnderstood: boolean;
  setUnderstood: (isUnderstood: boolean) => void;
  isBusy: boolean;
  /** What the last call threw. */
  fault: unknown;
  open: () => Promise<void>;
}

/** Step 8 of part 01, section 9: the person reads the warning and goes to the home page. */
export function useEnding(): Ending {
  const client = useQueryClient();
  const navigate = useNavigate();
  const { isBusy, fault, run } = useWork();
  const [place, setPlace] = useState("");
  const [isUnderstood, setUnderstood] = useState(false);
  return {
    place,
    setPlace,
    isUnderstood,
    setUnderstood,
    isBusy,
    fault,
    open: () =>
      run(async () => {
        // The guard still knows the user as one without a ready vault, and would send them back.
        await client.query({ ...meQuery, staleTime: 0 });
        await navigate(HOME, { replace: true });
      }),
  };
}
