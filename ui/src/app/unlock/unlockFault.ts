import { ApiFault } from "../../api/apiError";
import type { NoticeTone } from "../../design/primitives/NoticeBar";
import { errorText } from "../../i18n/codeText";
import type { TextFunction } from "../../i18n/useText";
import type { SecretKind } from "../../session/VaultCodeForm";

export interface FaultNotice {
  tone: NoticeTone;
  title: string;
  help: string;
}

/** The method list was changed (part 01, section 6.2). No new try can help. */
export function isDamaged(fault: unknown): boolean {
  return fault instanceof ApiFault && fault.code === "method_list_damaged";
}

/** Undefined: no wait, or the service named no time. */
export function secondsToWait(fault: unknown): number | undefined {
  return fault instanceof ApiFault && fault.code === "too_many_requests"
    ? fault.retryAfterSeconds
    : undefined;
}

const OWN_TEXTS: ReadonlyMap<string, readonly [NoticeTone, string]> = new Map([
  ["unlock_failed", ["danger", "refused"]],
  ["check_expired", ["warning", "expired"]],
  // The check belongs to an older login. A new try starts a new one.
  ["not_found", ["warning", "expired"]],
  ["vault_capacity_reached", ["warning", "capacity"]],
  ["method_list_damaged", ["danger", "damaged"]],
]);

/** The help that names a code, in the words for a key from a paper. */
const KEY_HELP: ReadonlyMap<string, string> = new Map([
  ["refused", "fresh.older_paper"],
  ["expired", "unlock.expired_key_help"],
]);

/**
 * The sentences of part 08, page P03.
 *
 * @param kind of the key that the person sent. The check group tells it, and not the field
 */
export function noticeOf(
  text: TextFunction,
  fault: unknown,
  kind: SecretKind,
): FaultNotice {
  const facts = fault instanceof ApiFault ? fault : { code: "internal_error" };
  const own = OWN_TEXTS.get(facts.code);
  if (own === undefined) {
    return { tone: "danger", title: errorText(text, facts).sentence, help: "" };
  }
  const [tone, name] = own;
  const keyHelp = kind === "RECOVERY_KEY" ? KEY_HELP.get(name) : undefined;
  return {
    tone,
    title: text(`unlock.${name}`),
    help: text(keyHelp ?? `unlock.${name}_help`),
  };
}
