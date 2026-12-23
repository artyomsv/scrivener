// The browser side of part 01, sections 7.2 and 8.5. A plain script, only WebCrypto, no library.

const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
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

function toHex(bytes) {
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

function uuidBytes(uuid) {
  return Uint8Array.from(uuid.replaceAll('-', '').match(/../g), (pair) => parseInt(pair, 16));
}

// Part 01, section 4.
function encodeFields(label, ...fields) {
  return concat(
    ...[utf8(label), ...fields].flatMap((field) => [
      Uint8Array.of(field.length >> 8, field.length & 0xff),
      field,
    ]),
  );
}

async function checkGroup(secret, kind) {
  const hash = await crypto.subtle.digest('SHA-256', concat(utf8(CHECK_LABELS[kind]), secret));
  const bits = new DataView(hash).getUint32(0) >>> 12;
  return [15, 10, 5, 0].map((shift) => ALPHABET[(bits >>> shift) & 31]).join('');
}

// Part 01, section 7.2. Gives { kind, secret } or { refused, ... }. It never gives back the text.
async function readCode(entered) {
  const text = entered
    .toUpperCase()
    .replace(/[\s-]/g, '')
    .replaceAll('O', '0')
    .replace(/[IL]/g, '1');
  const wrong = [...text].findIndex((character) => !ALPHABET.includes(character));
  if (wrong >= 0) {
    return { refused: 'character', group: Math.floor(wrong / 4) + 1 };
  }
  if (text.length === 32) {
    return { refused: 'check group missing' };
  }
  if (text.length !== 36) {
    return { refused: 'length', difference: text.length - 36 };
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
    if ((await checkGroup(secret, kind)) === text.slice(32)) {
      return { kind, secret };
    }
  }
  secret.fill(0);
  return { refused: 'check group' };
}

function hkdf(key, info) {
  const params = { name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info };
  return crypto.subtle.deriveBits(params, key, 256).then((bits) => new Uint8Array(bits));
}

function hkdfKey(bytes) {
  return crypto.subtle.importKey('raw', bytes, 'HKDF', false, ['deriveBits']);
}

// Part 01, section 8.5.
async function deriveUnlockKey(secret, input) {
  const info = encodeFields('docvault/v1/unlock-key', input.vaultId, utf8(input.kind));
  try {
    return await hkdf(await hkdfKey(secret), info);
  } finally {
    secret.fill(0);
  }
}

// Only for the spike: the app makes the public key on the server and never in the browser.
// DeriveKeyPair of RFC 9180, section 7.1.3. Its extract and its expand together are one HKDF.
async function derivePublicKey(unlockKey, vaultId, methodId) {
  const info = encodeFields('docvault/v1/method-key-pair', vaultId, methodId);
  const input = await hkdf(await hkdfKey(unlockKey), info);
  const suite = concat(utf8('HPKE-v1'), utf8('KEM'), Uint8Array.of(0x00, 0x20));
  const labeledInput = await hkdfKey(concat(suite, utf8('dkp_prk'), input));
  const privateKey = await hkdf(labeledInput, concat(Uint8Array.of(0, 32), suite, utf8('sk')));
  // PKCS 8 frame of a raw X25519 private key, RFC 8410.
  const frame = Uint8Array.of(0x30, 0x2e, 2, 1, 0, 0x30, 5, 6, 3, 0x2b, 0x65, 0x6e, 4, 0x22, 4, 0x20);
  const algorithm = { name: 'X25519' };
  const key = await crypto.subtle.importKey('pkcs8', concat(frame, privateKey), algorithm, true, ['deriveBits']);
  const { x } = await crypto.subtle.exportKey('jwk', key);
  const binary = atob(x.replaceAll('-', '+').replaceAll('_', '/'));
  return Uint8Array.from(binary, (character) => character.charCodeAt(0));
}

async function deriveKeys(entered, vaultId, methodId) {
  const read = await readCode(entered);
  if (read.refused) {
    return read;
  }
  const vault = uuidBytes(vaultId);
  const unlockKey = await deriveUnlockKey(read.secret, { vaultId: vault, kind: read.kind });
  const publicKey = await derivePublicKey(unlockKey, vault, uuidBytes(methodId));
  return { kind: read.kind, unlockKey: toHex(unlockKey), publicKey: toHex(publicKey) };
}
