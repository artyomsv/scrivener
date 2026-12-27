// The vault code and the recovery key (part 01, section 7). Both have the same form, and each has its
// own check group. An error never names the text, because the text opens the vault.

export type SecretKind = "VAULT_CODE" | "RECOVERY_KEY";

/** The caller overwrites "secret" after its use. */
export interface ReadSecret {
  mistake: null;
  secret: Uint8Array<ArrayBuffer>;
  kind: SecretKind;
}

export interface WrongCharacter {
  mistake: "WRONG_CHARACTER";
  /** Counted from 1. */
  group: number;
}

export interface WrongLength {
  mistake: "TOO_SHORT" | "TOO_LONG";
  /** How many characters are missing or too many. */
  characters: number;
}

export interface OtherMistake {
  mistake: "EMPTY" | "NO_CHECK_GROUP" | "WRONG_CHECK_GROUP";
}

export type SecretMistake = WrongCharacter | WrongLength | OtherMistake;

const SECRET_BYTES = 20;
const SECRET_CHARACTERS = 32;
const GROUP = 4;
const ALL_CHARACTERS = SECRET_CHARACTERS + GROUP;

/** Crockford Base32. */
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const READ_AS: Readonly<Record<string, string>> = { O: "0", I: "1", L: "1" };

const CHECK_TEXTS: Readonly<Record<SecretKind, string>> = {
  VAULT_CODE: "docvault vault code check v1",
  RECOVERY_KEY: "docvault recovery check v1",
};

/** The highest bits first. The number of bits must be a multiple of 5. */
function encode(bytes: Uint8Array): string {
  let text = "";
  let value = 0;
  let bits = 0;
  for (const byte of bytes) {
    value = (value << 8) | byte;
    bits += 8;
    while (bits >= 5) {
      bits -= 5;
      text += ALPHABET.charAt(value >> bits);
      value &= (1 << bits) - 1;
    }
  }
  return text;
}

function decode(characters: string): Uint8Array<ArrayBuffer> {
  const bytes = new Uint8Array((characters.length * 5) / 8);
  let value = 0;
  let bits = 0;
  let next = 0;
  for (const character of characters) {
    value = (value << 5) | ALPHABET.indexOf(character);
    bits += 5;
    if (bits >= 8) {
      bits -= 8;
      bytes[next++] = value >> bits;
      value &= (1 << bits) - 1;
    }
  }
  return bytes;
}

/** The first 20 bits of SHA-256 over the text of the kind and the secret. */
async function checkGroup(
  secret: Uint8Array,
  kind: SecretKind,
): Promise<string> {
  const label = new TextEncoder().encode(CHECK_TEXTS[kind]);
  const input = new Uint8Array(label.length + secret.length);
  input.set(label);
  input.set(secret, label.length);
  try {
    const hash = await crypto.subtle.digest("SHA-256", input);
    return encode(new Uint8Array(hash, 0, 5)).slice(0, GROUP);
  } finally {
    input.fill(0);
  }
}

async function charactersOf(
  secret: Uint8Array,
  kind: SecretKind,
): Promise<string> {
  if (secret.length !== SECRET_BYTES) {
    throw new RangeError("This is no unlock secret");
  }
  return encode(secret) + (await checkGroup(secret, kind));
}

/** Only after the user pressed "Show my vault code" or "Show my recovery key". */
export function makeUnlockSecret(): Uint8Array<ArrayBuffer> {
  return crypto.getRandomValues(new Uint8Array(SECRET_BYTES));
}

/** 9 groups of 4 characters with "-" between them. The last one is the check group. */
export async function writeSecretText(
  secret: Uint8Array,
  kind: SecretKind,
): Promise<string> {
  const characters = await charactersOf(secret, kind);
  return characters.replaceAll(/.{4}(?!$)/g, "$&-");
}

/** The QR code of a recovery key. No URL, because a phone camera would open it. */
export async function writeQrText(
  secret: Uint8Array,
  keyNumber: number | null,
): Promise<string> {
  const characters = await charactersOf(secret, "RECOVERY_KEY");
  if (keyNumber === null) return `DV1:${characters}`;
  if (!Number.isSafeInteger(keyNumber) || keyNumber < 1) {
    throw new RangeError("This is no key number");
  }
  return `DV1:${characters}:${String(keyNumber)}`;
}

/**
 * Some programs and phones make a long dash of "-". The minus sign, the soft hyphen and the space without a
 * width are in neither of the two groups of characters, and nobody sees the last two.
 */
const GAPS = /[\s\p{Dash_Punctuation}\u2212\u00AD\u200B]/gu;

export function withoutGaps(entered: string): string {
  return entered.replaceAll(GAPS, "");
}

/** Only a-z: toUpperCase alone turns other letters into two that are valid. */
function normalize(entered: string): string[] {
  const text = withoutGaps(entered).replaceAll(/[a-z]/g, (letter) =>
    letter.toUpperCase(),
  );
  return Array.from(text, (character) => READ_AS[character] ?? character);
}

/**
 * A pasted text in groups of 4 characters, as it is read. The last one takes all that is too much, so that
 * the check finds it.
 */
export function groupsOf(entered: string, max: number): string[] {
  const text = normalize(entered).join("");
  const count = Math.min(max, Math.ceil(text.length / GROUP));
  return Array.from({ length: count }, (_, index) => {
    const end = index === max - 1 ? text.length : (index + 1) * GROUP;
    return text.slice(index * GROUP, end);
  });
}

export function hasWrongCharacter(entered: string): boolean {
  return normalize(entered).some((each) => !ALPHABET.includes(each));
}

/** Reads a text that a person or a password app entered (part 01, section 7.2). */
export async function readSecretText(
  entered: string,
): Promise<ReadSecret | SecretMistake> {
  const characters = normalize(entered);
  if (characters.length === 0) return { mistake: "EMPTY" };

  const wrong = characters.findIndex((each) => !ALPHABET.includes(each));
  if (wrong >= 0) {
    return { mistake: "WRONG_CHARACTER", group: Math.floor(wrong / GROUP) + 1 };
  }
  if (characters.length === SECRET_CHARACTERS) {
    return { mistake: "NO_CHECK_GROUP" };
  }
  const missing = ALL_CHARACTERS - characters.length;
  if (missing > 0) return { mistake: "TOO_SHORT", characters: missing };
  if (missing < 0) return { mistake: "TOO_LONG", characters: -missing };

  const text = characters.join("");
  const secret = decode(text.slice(0, SECRET_CHARACTERS));
  const group = text.slice(SECRET_CHARACTERS);
  for (const kind of ["VAULT_CODE", "RECOVERY_KEY"] as const) {
    if (group === (await checkGroup(secret, kind))) {
      return { mistake: null, secret, kind };
    }
  }
  secret.fill(0);
  return { mistake: "WRONG_CHECK_GROUP" };
}
