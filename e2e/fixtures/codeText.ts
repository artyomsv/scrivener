// The text of a vault code and of a recovery key (part 01, section 7): 9 groups of 4 characters. The
// last group is for the check.

const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const SHAPE = /[0-9A-HJKMNP-TV-Z]{4}(?:-?[0-9A-HJKMNP-TV-Z]{4}){8}/g;
const SECRET_CHARACTERS = 32;

/** The 20 bytes of a code. It does not look at the check group. */
export function secretOf(code: string): Buffer {
  const characters = code.replaceAll("-", "").slice(0, SECRET_CHARACTERS);
  const bits = Array.from(characters, (each) =>
    ALPHABET.indexOf(each).toString(2).padStart(5, "0"),
  ).join("");
  return Buffer.from(
    (bits.match(/.{8}/g) ?? []).map((byte) => Number.parseInt(byte, 2)),
  );
}

export function isCode(text: string): boolean {
  return text.replaceAll(SHAPE, "") === "" && text !== "";
}

/** For a log or a report: each text with the form of a code is replaced. */
export function hideCodes(text: string): string {
  return text.replaceAll(SHAPE, "(a vault code)");
}

/** The forms in which a secret could be in an address, a body, a header or a storage. */
export function formsOf(bytes: Buffer): string[] {
  return [
    bytes.toString("latin1"),
    bytes.toString("hex"),
    bytes.toString("base64").replace(/=+$/, ""),
    bytes.toString("base64url"),
    bytes.join(),
  ];
}
