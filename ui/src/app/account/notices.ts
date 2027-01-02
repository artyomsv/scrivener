import type { FormFault } from "../../design/forms/refusal";

/** What the page says about the last step. It stays until the next one. */
export type Notice =
  | { kind: "fresh_login" }
  | { kind: "login_away" }
  /** Another person has logged in, in another tab. Nothing was sent. */
  | { kind: "other_login" }
  /** The answer was lost, and the account is not closing. */
  | { kind: "still_there" }
  /** The answer was lost, and the service does not say how it ended. */
  | { kind: "unknown"; step: "DELETION" | "CANCEL" }
  | { kind: "cancelled" }
  /** The deletion started before the cancel came. */
  | { kind: "too_late" }
  | { kind: "not_cancelled"; fault: FormFault }
  | { kind: "refused"; fault: FormFault };

const CANCELLED: Notice = { kind: "cancelled" };

/** The steps of the page while the account is closing. All others belong to the page before. */
const OF_CLOSING = ["other_login", "too_late", "not_cancelled"];
const ONLY_OF_CLOSING = ["too_late", "not_cancelled"];

/** Another tab or another device can change the account, and then an old notice would say what is not true. */
export function noticeFor(
  notice: Notice | null,
  isClosing: boolean,
): Notice | null {
  if (notice === null) return null;
  if (notice.kind === "unknown") {
    // The state of now is the answer that was lost: a deletion that works closes the account, and a cancel
    // that works opens it again.
    if (notice.step === "DELETION") return isClosing ? null : notice;
    return isClosing ? notice : CANCELLED;
  }
  const isRight = isClosing
    ? OF_CLOSING.includes(notice.kind)
    : !ONLY_OF_CLOSING.includes(notice.kind);
  return isRight ? notice : null;
}
