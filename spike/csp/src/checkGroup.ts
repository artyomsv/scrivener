export type SecretKind = 'vaultCode' | 'recoveryKey' | 'mistake';

const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const LABELS = {
  vaultCode: 'docvault vault code check v1',
  recoveryKey: 'docvault recovery check v1',
};

/** Rules of part 01, sections 7.1 and 7.2, short form: any mistake gives one answer. */
export async function kindOf(entered: string): Promise<SecretKind> {
  const text = entered
    .toUpperCase()
    .replace(/[\s-]/g, '')
    .replaceAll('O', '0')
    .replace(/[IL]/g, '1');
  if (text.length !== 36 || [...text].some((character) => !ALPHABET.includes(character))) {
    return 'mistake';
  }
  const secret = decode(text.slice(0, 32));
  for (const kind of ['vaultCode', 'recoveryKey'] as const) {
    if ((await checkGroup(LABELS[kind], secret)) === text.slice(32)) return kind;
  }
  return 'mistake';
}

/** 8 characters are 5 bytes. */
function decode(text: string): Uint8Array {
  const bits = [...text].map((c) => ALPHABET.indexOf(c).toString(2).padStart(5, '0')).join('');
  return Uint8Array.from({ length: 20 }, (_, i) => parseInt(bits.slice(i * 8, i * 8 + 8), 2));
}

async function checkGroup(label: string, secret: Uint8Array): Promise<string> {
  const input = new Uint8Array([...new TextEncoder().encode(label), ...secret]);
  const hash = new DataView(await crypto.subtle.digest('SHA-256', input));
  const first20Bits = hash.getUint32(0) >>> 12;
  return [15, 10, 5, 0].map((shift) => ALPHABET[(first20Bits >>> shift) & 31]).join('');
}
