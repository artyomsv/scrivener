// The text of a vault code and of a recovery key (part 01, section 7): 9 groups of 4 characters. The
// last group is for the check.

const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const SHAPE = /[0-9A-HJKMNP-TV-Z]{4}(?:-?[0-9A-HJKMNP-TV-Z]{4}){8}/g;
/**
 * The first 8 groups are the whole secret. On the sheet of a recovery key, other words stand before the
 * last group. The same kind of sign stands between all groups: "-", white space or nothing. Else an ID
 * beside a word looks like a sheet. The row of all characters and a long number are no code.
 */
const SHEET =
  /(?<![0-9A-Za-z-])(?!0123456789ABCDEFGHJKMNPQRSTVWXYZ)(?!(?:(?:[\s-]|\\[nrt])*\d){32})[0-9A-HJKMNP-TV-Z]{4}(?:(?:-[0-9A-HJKMNP-TV-Z]{4}){7,}|(?:(?:\s|\\[nrt])+[0-9A-HJKMNP-TV-Z]{4}){7,}|(?:[0-9A-HJKMNP-TV-Z]{4}){7,})/g;
const SECRET_CHARACTERS = 32;
const HIDDEN = "(a vault code)";
/** So many characters of a known code are hidden also alone. */
const PIECE = 8;
/** Playwright puts such marks around the characters that differ. */
const COLOURS = new RegExp(`${String.fromCharCode(27)}\\[[0-9;?]*[@-~]`, "g");
/** One character that can be of a code, or a sign that can stand inside one, such as "&#45;". */
const SIGNS = /&#?[0-9a-z]{2,8};|\\u001b\[[0-9;]*m|\\[nrt]|[0-9a-z]/gi;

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

/** Also a code that is cut, or has line breaks, borders or HTML signs inside. */
function hidePieces(text: string, code: string): string {
  const signs = [...text.matchAll(SIGNS)].filter(([sign]) => sign.length === 1);
  const all = signs.map(([sign]) => sign.toUpperCase()).join("");
  const plain = code.replaceAll("-", "");
  const ofCode = new Set<number>();
  for (let start = 0; start + PIECE <= plain.length; start++) {
    const piece = plain.slice(start, start + PIECE);
    for (
      let at = all.indexOf(piece);
      at >= 0;
      at = all.indexOf(piece, at + 1)
    ) {
      for (let each = at; each < at + PIECE; each++) ofCode.add(each);
    }
  }
  let shown = "";
  let next = 0;
  signs.forEach(({ index }, number) => {
    if (!ofCode.has(number)) return;
    if (!ofCode.has(number - 1)) shown += text.slice(next, index) + HIDDEN;
    next = index + 1;
  });
  return shown + text.slice(next);
}

/**
 * For a log or a report: each text with the form of a code is replaced, and each piece of a known code.
 * The colours go first, because one of them can stand inside a code, and the log drops them later.
 */
export function hideCodes(text: string, known: Iterable<string> = []): string {
  let shown = text.replaceAll(COLOURS, "");
  for (const code of known) shown = hidePieces(shown, code);
  return shown.replaceAll(SHAPE, HIDDEN).replaceAll(SHEET, HIDDEN);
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
