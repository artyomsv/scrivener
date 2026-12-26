import { apiFetch } from "../../api/apiFetch";
import type { MethodKind, MethodView } from "../../api/generated";

interface NewMethodInput {
  kind: MethodKind;
  /** The older method of this kind. */
  replaces?: string;
}

/** Stores a code or a key without its text. The same key at a second try makes no second method. */
export function storeMethod(
  json: NewMethodInput,
  idempotencyKey: string,
  checkId?: string,
): Promise<MethodView> {
  return apiFetch("/api/vault/methods", {
    method: "POST",
    json,
    userAction: true,
    idempotencyKey,
    ...(checkId === undefined ? {} : { checkId }),
  });
}
