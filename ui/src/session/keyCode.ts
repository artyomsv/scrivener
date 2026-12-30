/** The text of writeQrText. The number of the key can be missing. */
const KEY_CODE = /^DV1:([0-9A-HJKMNP-TV-Z]{36})(?::[1-9]\d*)?$/;

/**
 * The 9 groups of the key in a QR code (part 01, section 7.1). Null: this is another code, and nobody may
 * show or open its text. The form still checks the groups as if a person had typed them.
 */
export function groupsOfKeyCode(scanned: string): string[] | null {
  const [, characters] = KEY_CODE.exec(scanned) ?? [];
  return characters?.match(/.{4}/g) ?? null;
}
