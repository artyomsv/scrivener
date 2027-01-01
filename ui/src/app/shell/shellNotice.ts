import type { ReactNode } from "react";
import type { NoticeTone } from "../../design/primitives/NoticeBar";

/** Part 08, section 6.2: the most important one comes first, and only one is shown. */
export const NOTICE_ORDER = [
  "lock_failed",
  "stay_failed",
  "no_connection",
  "vault_capacity",
  "key_change",
  "ai_limit",
  "keys_damaged",
  "secret_unfinished",
  "recovery_used",
] as const;

export interface ShellNotice {
  kind: (typeof NOTICE_ORDER)[number];
  tone: NoticeTone;
  title: string;
  /** What to do. */
  help?: string;
  actions?: ReactNode;
}

export function mostImportant(
  notices: readonly ShellNotice[],
): ShellNotice | undefined {
  return notices.toSorted(
    (one, other) =>
      NOTICE_ORDER.indexOf(one.kind) - NOTICE_ORDER.indexOf(other.kind),
  )[0];
}
