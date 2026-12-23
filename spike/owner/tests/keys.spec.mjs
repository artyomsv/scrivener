import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, expectResult, shoot, test } from './base.mjs';

const source = readFileSync(join(import.meta.dirname, '../site/java-keys.js'), 'utf8');

/** The page then gets this file and not the right one. */
const plant = (page, body) =>
  page.route('**/java-keys.js', (route) => route.fulfill({ contentType: 'text/javascript', body }));

async function compare(page) {
  await page.goto('keys.html');
  await page.locator('#start').click();
}

test('test 3: the keys are the same, also after a reload', async ({ page }, info) => {
  for (let load = 0; load < 2; load++) {
    await compare(page);
    const text = await expectResult(page, 'PASSED', 'This browser and Java make the same keys.');
    expect(text).toContain('TEST codes: 12');
    expect(text).toContain('Public keys: same as Java');
    expect(text).toContain('Codes with one wrong character: all refused');
    expect(text).not.toMatch(/[0-9a-f]{32}/);
  }
  await shoot(page, info, 'result-3-passed');
});

for (const [field, line] of [
  ['unlockKey', 'Unlock keys: different for V12'],
  ['publicKey', 'Public keys: different for V12'],
]) {
  test(`test 3: one wrong digit in ${field} is FAILED`, async ({ page }, info) => {
    const planted = source.replace(new RegExp(`(${field}: ')(.)`), (_, start, digit) => start + (digit === '0' ? '1' : '0'));
    expect(planted).not.toBe(source);
    await plant(page, planted);
    await compare(page);
    expect(await expectResult(page, 'FAILED', 'Something is different.')).toContain(line);
    await shoot(page, info, `result-3-${field}`);
  });
}

test('test 3: a wrong code in the list is FAILED', async ({ page }) => {
  await plant(page, source.replace("code: '000G", "code: '100G"));
  await compare(page);
  expect(await expectResult(page, 'FAILED', 'Something is different.')).toContain('Codes: not read: V12');
});

test('test 3: a browser without X25519 says so', async ({ page }) => {
  await page.addInitScript(() => {
    crypto.subtle.generateKey = () => Promise.reject(new DOMException('TEST', 'NotSupportedError'));
  });
  await compare(page);
  const text = await expectResult(page, 'PASSED', 'This browser has no X25519');
  expect(text).toContain('Public keys: not tested');
});
