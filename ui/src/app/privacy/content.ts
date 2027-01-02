import type { IconName } from "../../design/primitives/Icon";

// What stands on the privacy page, as keys of fixed texts. The words are in the translation files.

/** The version and the day of the text. Change both with each change of a sentence. */
export const TEXT_VERSION = { number: "6", date: "2027-01-02" };

/**
 * "now": true in the app of today. "planned": a promise of the specification whose function does not work
 * yet, and the page says so. The change that finishes a function, or that stores a new kind of data, also
 * changes its row here (part 10, section 20).
 */
export type State = "now" | "planned";

export interface Fact {
  /** The key is "privacy.<id>", with the ends that its part of the page needs. */
  id: string;
  state: State;
}

export const STORED: readonly Fact[] = [
  { id: "stored_login", state: "now" },
  { id: "stored_password", state: "now" },
  { id: "stored_events", state: "now" },
  { id: "stored_device", state: "now" },
  { id: "stored_account", state: "now" },
  { id: "stored_cookie", state: "now" },
  { id: "stored_browser", state: "now" },
  { id: "stored_keys", state: "now" },
  { id: "stored_sessions", state: "now" },
  { id: "stored_files", state: "now" },
  { id: "stored_sizes", state: "now" },
  { id: "stored_log", state: "now" },
  { id: "stored_deletions", state: "now" },
  { id: "stored_requests", state: "now" },
  { id: "stored_backups", state: "now" },
  { id: "stored_texts", state: "planned" },
  { id: "stored_years", state: "planned" },
  { id: "stored_questions", state: "planned" },
  { id: "stored_jobs", state: "planned" },
  { id: "stored_ai", state: "planned" },
];

export interface Answer {
  icon: IconName;
  textKey: string;
}

const YES: Answer = { icon: "document", textKey: "privacy.yes" };
const NO: Answer = { icon: "cross", textKey: "privacy.no" };

export interface Reader extends Fact {
  copy: Answer;
  server: Answer;
  ai: Answer;
}

export const READERS: readonly Reader[] = [
  { id: "read_login", state: "now", copy: YES, server: YES, ai: NO },
  // The login service stores each login, and the device as long as the login is open.
  { id: "read_times", state: "now", copy: YES, server: YES, ai: NO },
  {
    id: "read_files",
    state: "now",
    copy: NO,
    server: { icon: "clock", textKey: "privacy.while_vault_open" },
    ai: NO,
  },
  { id: "read_sizes", state: "now", copy: YES, server: YES, ai: NO },
  {
    id: "read_texts",
    state: "planned",
    copy: NO,
    server: { icon: "clock", textKey: "privacy.while_open" },
    ai: { icon: "arrow", textKey: "privacy.only_approved" },
  },
];

export const KEPT: readonly Fact[] = [
  { id: "kept_account", state: "now" },
  { id: "kept_events", state: "now" },
  { id: "kept_device", state: "now" },
  { id: "kept_cookie", state: "now" },
  { id: "kept_browser", state: "now" },
  { id: "kept_files", state: "now" },
  { id: "kept_backups", state: "now" },
  { id: "kept_log", state: "now" },
  { id: "kept_deletions", state: "now" },
  { id: "kept_sessions", state: "now" },
  { id: "kept_requests", state: "now" },
  // The log is written today, and only its 14 days are planned. The text says both.
  { id: "kept_technical", state: "now" },
  { id: "kept_texts", state: "planned" },
  { id: "kept_jobs", state: "planned" },
  { id: "kept_log_account", state: "planned" },
  { id: "kept_ai", state: "planned" },
];

export const RIGHTS: readonly Fact[] = [
  { id: "right_files", state: "now" },
  { id: "right_rename", state: "now" },
  { id: "right_delete_document", state: "now" },
  // The text names what an export has today. The row below it has the rest.
  { id: "right_export", state: "planned" },
  { id: "right_export_rest", state: "planned" },
  { id: "right_see", state: "planned" },
  { id: "right_correct", state: "planned" },
  { id: "right_consent", state: "planned" },
  { id: "right_delete", state: "planned" },
];

/** The parts of the page in their order. */
export const PARTS = [
  "stores",
  "reads",
  "ai",
  "kept",
  "log",
  "rights",
  "contact",
] as const;

export type Part = (typeof PARTS)[number];
