import { apiFetch } from "../../api/apiFetch";
import type { MethodKind, MethodView } from "../../api/generated";

/** The answer has no type yet, because the service does not have this path (E10-09). */
function textOf(answer: unknown, name: "id" | "createdAt"): string {
  const values = new Map<string, unknown>(Object.entries(answer ?? {}));
  const value = values.get(name);
  if (typeof value !== "string") throw new TypeError("An answer is not whole");
  return value;
}

interface NewMethodInput {
  kind: MethodKind;
  /** The older method of this kind. */
  replaces?: string;
}

/** Stores a code or a key without its text. The same key at a second try makes no second method. */
export async function storeMethod(
  json: NewMethodInput,
  idempotencyKey: string,
): Promise<Pick<MethodView, "id" | "createdAt">> {
  const answer: unknown = await apiFetch("/api/vault/methods", {
    method: "POST",
    json,
    userAction: true,
    idempotencyKey,
  });
  return { id: textOf(answer, "id"), createdAt: textOf(answer, "createdAt") };
}
