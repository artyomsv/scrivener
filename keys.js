import { JAVA_KEYS } from './java-keys.js';
import { $, attempt, hideResult, showResult } from './page.js';
import { ALPHABET, derivePublicKey, deriveUnlockKey, hasX25519, readCode, toHex } from './vault-code.js';

const TEST = '3, same keys';

/** Shows only numbers and names, never a key. */
async function compare(withPublicKey) {
  const wrong = { code: [], unlock: [], public: [] };
  for (const row of JAVA_KEYS) {
    const read = await readCode(row.code);
    if (read.kind !== row.kind) {
      wrong.code.push(row.name);
      continue;
    }
    const unlockKey = await deriveUnlockKey(read.secret, row.vaultId, row.kind);
    if (toHex(unlockKey) !== row.unlockKey) wrong.unlock.push(row.name);
    if (withPublicKey) {
      const publicKey = await derivePublicKey(unlockKey, row.vaultId, row.methodId);
      if (toHex(publicKey) !== row.publicKey) wrong.public.push(row.name);
    }
  }
  return wrong;
}

/** Changes each character of the first code once. The check group must find each change. */
async function missedChanges() {
  const code = JAVA_KEYS[0].code;
  let missed = 0;
  for (let i = 0; i < code.length; i++) {
    if (code[i] === '-') continue;
    const other = ALPHABET[(ALPHABET.indexOf(code[i]) + 1) % 32];
    const read = await readCode(code.slice(0, i) + other + code.slice(i + 1));
    if (!read.checkGroupWrong) missed++;
  }
  return missed;
}

$('start').addEventListener('click', () => {
  hideResult();
  attempt(TEST, async () => {
    const withPublicKey = await hasX25519();
    const wrong = await compare(withPublicKey);
    const missed = await missedChanges();
    const line = (names) => (names.length ? `different for ${names.join(', ')}` : 'same as Java');
    const passed = JAVA_KEYS.length > 1 && !Object.values(wrong).flat().length && missed === 0;
    let why = 'This browser and Java make the same keys.';
    if (!passed) why = 'Something is different. Copy the result.';
    else if (!withPublicKey) why = 'The unlock keys are the same. This browser has no X25519, so it made no public key.';
    showResult({
      test: TEST,
      passed,
      why,
      lines: [
        `TEST codes: ${JAVA_KEYS.length}`,
        `Codes: ${wrong.code.length ? `not read: ${wrong.code.join(', ')}` : 'all read'}`,
        `Unlock keys: ${line(wrong.unlock)}`,
        `Public keys: ${withPublicKey ? line(wrong.public) : 'not tested, the browser has no X25519'}`,
        `Codes with one wrong character: ${missed ? `${missed} not found` : 'all refused'}`,
      ],
    });
  });
});
