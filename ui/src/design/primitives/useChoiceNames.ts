import { useId } from "react";

export interface ChoiceNames {
  labelId: string;
  hintId: string;
  aria: { "aria-labelledby": string; "aria-describedby"?: string };
}

/** Joins a box with its label, and with its error and hint if they are there. */
export function useChoiceNames(
  hint: string | undefined,
  errorId?: string,
): ChoiceNames {
  const labelId = useId();
  const hintId = useId();
  const describedBy = [errorId, hint !== undefined && hintId]
    .filter(Boolean)
    .join(" ");
  return {
    labelId,
    hintId,
    aria: {
      "aria-labelledby": labelId,
      ...(describedBy === "" ? {} : { "aria-describedby": describedBy }),
    },
  };
}
