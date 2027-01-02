import type { AccountView } from "../../api/generated";
import type { FormFault } from "../../design/forms/refusal";
import type { Sent } from "./lostAnswer";

/** What the page says about the last step. It stays until the next one. */
export type Notice =
  | { kind: "fresh_login" }
  | { kind: "login_away" }
  /** Another person has logged in, in another tab. Nothing was sent. */
  | { kind: "other_login" }
  /** The connection was gone before the request. */
  | { kind: "not_sent"; fault: FormFault }
  /** The answer was lost, and the account is not closing. */
  | { kind: "still_there"; sent: Sent }
  /** The answer was lost, and no later one came yet. "seen": when the last answer before it came. */
  | { kind: "unknown"; sent: Sent; seen: number }
  | { kind: "cancelled" }
  /** The deletion started before the cancel came. */
  | { kind: "too_late" }
  | { kind: "not_cancelled"; fault: FormFault }
  | { kind: "refused"; fault: FormFault };

export type View = "own" | "planned" | "running";

export function viewOf({ state, deletion }: AccountView): View {
  if (state !== "CLOSING") return "own";
  return deletion?.state === "PLANNED" ? "planned" : "running";
}

const OF_VIEW: Readonly<Record<View, readonly Notice["kind"][]>> = {
  own: [
    "fresh_login",
    "login_away",
    "other_login",
    "not_sent",
    "still_there",
    "cancelled",
    "refused",
  ],
  planned: ["other_login", "not_sent", "not_cancelled"],
  running: ["other_login", "too_late"],
};

/**
 * Another tab or another device can change the account, and then an old notice would say what is not true. Null:
 * it is over. An unknown end only waits for its answer (lostAnswer.ts).
 */
export function noticeFor(notice: Notice | null, view: View): Notice | null {
  if (notice === null || notice.kind === "unknown") return notice;
  return OF_VIEW[view].includes(notice.kind) ? notice : null;
}

/**
 * A closing account already says more than the unknown end of a deletion. The one of a cancel stays in each view:
 * it waits until the page knows whose account it is, and "Look again" must be there so long.
 */
export function isShown(notice: Notice, view: View): boolean {
  if (notice.kind !== "unknown") return true;
  return notice.sent.step === "CANCEL" || view === "own";
}
