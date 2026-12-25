// Part 01, sections 4, 7 and 8.5. Only WebCrypto, no library. From the crypto part of spike 1,
// with two functions more: makeCode and markOf.

export const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const CHECK_LABELS = {
  VAULT_CODE: 'docvault vault code check v1',
  RECOVERY_KEY: 'docvault recovery check v1',
};

function utf8(text) {
  return new TextEncoder().encode(text);
}

function concat(...parts) {
  const all = new Uint8Array(parts.reduce((length, part) => length + part.length, 0));
  let offset = 0;
  for (const part of parts) {
    all.set(part, offset);
    offset += part.length;
  }
  return all;
}

export function toHex(bytes) {
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

function uuidBytes(uuid) {
  return Uint8Array.from(uuid.replaceAll('-', '').match(/../g), (pair) => parseInt(pair, 16));
}

function encodeFields(label, ...fields) {
  return concat(
    ...[utf8(label), ...fields].flatMap((field) => [
      Uint8Array.of(field.length >> 8, field.length & 0xff),
      field,
    ]),
  );
}

async function sha256(...parts) {
  return new Uint8Array(await crypto.subtle.digest('SHA-256', concat(...parts)));
}

async function checkGroup(secret, kind) {
  const hash = await sha256(utf8(CHECK_LABELS[kind]), secret);
  const bits = new DataView(hash.buffer).getUint32(0) >>> 12;
  return [15, 10, 5, 0].map((shift) => ALPHABET[(bits >>> shift) & 31]).join('');
}

/** A new random TEST code with the check group of the vault code. */
export async function makeCode() {
  const secret = crypto.getRandomValues(new Uint8Array(20));
  const bits = Array.from(secret, (byte) => byte.toString(2).padStart(8, '0')).join('');
  const text = bits.match(/.{5}/g).map((five) => ALPHABET[parseInt(five, 2)]).join('');
  const code = (text + (await checkGroup(secret, 'VAULT_CODE'))).match(/.{4}/g).join('-');
  return { code, mark: await markOf(secret) };
}

/** A short name of a code, to compare two devices. Nobody can make the code from it. */
export async function markOf(secret) {
  return toHex((await sha256(utf8('TEST mark'), secret)).slice(0, 4));
}

/** Section 7.2. Gives { kind, secret } or { refused }. It never gives back the text. */
export async function readCode(entered) {
  const text = entered
    .toUpperCase()
    .replace(/[\s-]/g, '')
    .replaceAll('O', '0')
    .replace(/[IL]/g, '1');
  if (text === '') return { refused: 'The field is empty.' };
  const wrong = [...text].findIndex((character) => !ALPHABET.includes(character));
  if (wrong >= 0) {
    return { refused: `Group ${Math.floor(wrong / 4) + 1} has a wrong character.` };
  }
  if (text.length !== 36) {
    return { refused: `The code has ${text.length} characters and not 36.` };
  }
  const secret = new Uint8Array(20);
  let bits = 0;
  let count = 0;
  let next = 0;
  for (const character of text.slice(0, 32)) {
    bits = ((bits << 5) | ALPHABET.indexOf(character)) & 0xfff;
    count += 5;
    if (count >= 8) {
      count -= 8;
      secret[next++] = (bits >>> count) & 0xff;
    }
  }
  for (const kind of Object.keys(CHECK_LABELS)) {
    if ((await checkGroup(secret, kind)) === text.slice(32)) return { kind, secret };
  }
  secret.fill(0);
  return { refused: 'There is a mistake in the code.', checkGroupWrong: true };
}

function hkdfKey(bytes) {
  return crypto.subtle.importKey('raw', bytes, 'HKDF', false, ['deriveBits']);
}

async function hkdf(key, info) {
  const params = { name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info };
  return new Uint8Array(await crypto.subtle.deriveBits(params, key, 256));
}

export async function deriveUnlockKey(secret, vaultId, kind) {
  const info = encodeFields('docvault/v1/unlock-key', uuidBytes(vaultId), utf8(kind));
  return hkdf(await hkdfKey(secret), info);
}

export async function hasX25519() {
  try {
    await crypto.subtle.generateKey({ name: 'X25519' }, false, ['deriveBits']);
    return true;
  } catch {
    return false;
  }
}

/**
 * Only for the spike: the app makes the public key on the server.
 * DeriveKeyPair of RFC 9180, section 7.1.3. Its extract and its expand together are one HKDF.
 */
export async function derivePublicKey(unlockKey, vaultId, methodId) {
  const info = encodeFields('docvault/v1/method-key-pair', uuidBytes(vaultId), uuidBytes(methodId));
  const input = await hkdf(await hkdfKey(unlockKey), info);
  const suite = concat(utf8('HPKE-v1'), utf8('KEM'), Uint8Array.of(0x00, 0x20));
  const labeledInput = await hkdfKey(concat(suite, utf8('dkp_prk'), input));
  const privateKey = await hkdf(labeledInput, concat(Uint8Array.of(0, 32), suite, utf8('sk')));
  // PKCS 8 frame of a raw X25519 private key, RFC 8410.
  const frame = Uint8Array.of(0x30, 0x2e, 2, 1, 0, 0x30, 5, 6, 3, 0x2b, 0x65, 0x6e, 4, 0x22, 4, 0x20);
  const key = await crypto.subtle.importKey(
    'pkcs8',
    concat(frame, privateKey),
    { name: 'X25519' },
    true,
    ['deriveBits'],
  );
  const { x } = await crypto.subtle.exportKey('jwk', key);
  const binary = atob(x.replaceAll('-', '+').replaceAll('_', '/'));
  return Uint8Array.from(binary, (character) => character.charCodeAt(0));
}
