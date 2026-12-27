import type { MethodKind, MethodView } from "../../api/generated";
import type { IconName } from "../../design/primitives/Icon";
import type { TextFunction } from "../../i18n/useText";

export const KEY_ICONS: Readonly<Record<MethodKind, IconName>> = {
  VAULT_CODE: "key",
  RECOVERY_KEY: "paper-key",
};

/** "Recovery key no. 1". The number is there only when the vault is open and its content can be read. */
export function keyTitle(
  text: TextFunction,
  { kind, keyNumber, contentDamaged, oldKeyMissing }: MethodView,
  isOpen: boolean,
): string {
  if (kind === "VAULT_CODE") return text("keys.vault_code");
  if (!isOpen || contentDamaged === true || oldKeyMissing === true) {
    return text("keys.recovery_key");
  }
  // Part 03, section 9.1: a missing number is 1.
  return text("keys.recovery_key_number", { number: keyNumber ?? 1 });
}

/** The new method that waits for its test beside the tested one of its kind. */
export function unfinishedKind(
  methods: readonly MethodView[],
): MethodKind | undefined {
  const tested = methods.filter(({ state }) => state === "ACTIVE");
  return methods.find(
    ({ kind, state }) =>
      state !== "ACTIVE" && tested.some((each) => each.kind === kind),
  )?.kind;
}
