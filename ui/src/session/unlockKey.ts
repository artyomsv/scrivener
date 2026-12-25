import { apiFetch } from "../api/apiFetch";
import type { SecretKind } from "./unlockSecret";

// The unlock key (part 01, section 8.5), made with WebCrypto and no library. The secret and the key
// open the vault, so no error names them. Call this file from an event handler: a query or a mutation
// would keep the secret in its cache.

export interface UnlockKeyInput {
  /** 16 bytes. */
  vaultId: Uint8Array;
  kind: SecretKind;
}

export interface UnlockKeyCall {
  checkId: string;
  vaultId: string;
  kind: SecretKind;
}

const LABEL = "docvault/v1/unlock-key";
const SECRET_BYTES = 20;
const ID_BYTES = 16;
const KEY_BITS = 256;
const LENGTH_BYTES = 2;
const MAX_FIELD_BYTES = 65_535;
const UUID = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i;

function utf8(text: string): Uint8Array {
  return new TextEncoder().encode(text);
}

function idBytes(id: string): Uint8Array {
  if (!UUID.test(id)) throw new RangeError("This is no ID");
  const pairs = id.replaceAll("-", "").match(/../g) ?? [];
  return Uint8Array.from(pairs, (pair) => Number.parseInt(pair, 16));
}

/** The fixed encoding of part 01, section 4: each part has its length in 2 bytes before it. */
export function encodeFields(
  label: string,
  ...fields: readonly Uint8Array[]
): Uint8Array<ArrayBuffer> {
  const parts = [utf8(label), ...fields];
  if (parts.some((part) => part.length > MAX_FIELD_BYTES)) {
    throw new RangeError("A field is too long");
  }
  const size = parts.reduce((sum, part) => sum + LENGTH_BYTES + part.length, 0);
  const bytes = new Uint8Array(size);
  const view = new DataView(bytes.buffer);
  let next = 0;
  for (const part of parts) {
    view.setUint16(next, part.length);
    bytes.set(part, next + LENGTH_BYTES);
    next += LENGTH_BYTES + part.length;
  }
  return bytes;
}

/** Overwrites "secret", also after an error. The caller overwrites the key after its use. */
export async function deriveUnlockKey(
  secret: Uint8Array<ArrayBuffer>,
  input: UnlockKeyInput,
): Promise<Uint8Array<ArrayBuffer>> {
  try {
    if (secret.length !== SECRET_BYTES || input.vaultId.length !== ID_BYTES) {
      throw new RangeError("The secret or the vault ID has a wrong length");
    }
    const info = encodeFields(LABEL, input.vaultId, utf8(input.kind));
    const key = await crypto.subtle.importKey("raw", secret, "HKDF", false, [
      "deriveBits",
    ]);
    const salt = new Uint8Array(0);
    const params = { name: "HKDF", hash: "SHA-256", salt, info };
    return new Uint8Array(
      await crypto.subtle.deriveBits(params, key, KEY_BITS),
    );
  } finally {
    secret.fill(0);
  }
}

/**
 * Makes the unlock key and sends it for one check. Overwrites "secret" and the key, also after an
 * error. Only after a click or a submit of the user.
 */
export async function sendUnlockKey(
  secret: Uint8Array<ArrayBuffer>,
  { checkId, vaultId, kind }: UnlockKeyCall,
): Promise<unknown> {
  let unlockKey: Uint8Array<ArrayBuffer> | null = null;
  try {
    unlockKey = await deriveUnlockKey(secret, {
      vaultId: idBytes(vaultId),
      kind,
    });
    return await apiFetch("/api/vault/checks/{checkId}/unlock-key", {
      method: "PUT",
      ids: { checkId },
      raw: unlockKey,
      userAction: true,
    });
  } finally {
    // An ID that is not valid stops the call before the derivation.
    secret.fill(0);
    unlockKey?.fill(0);
  }
}
