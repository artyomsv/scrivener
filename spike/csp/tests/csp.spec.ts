import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { appendFileSync, mkdirSync } from 'node:fs';
import { expect, type Page, test, type TestInfo } from '@playwright/test';

interface Violation {
  directive: string;
  blocked: string;
  source: string;
  line: number;
  sample: string;
  element: string;
  text: string;
}

const RESULTS = 'results';
const TRUSTED_TYPES = "; require-trusted-types-for 'script'";
const POLICY =
  "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:; " +
  "font-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none'; " +
  `form-action 'self'; frame-ancestors 'none'; object-src 'none'${TRUSTED_TYPES}`;
const VAULT_CODE = '000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM';
const RECOVERY_KEY = '000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN';
const RECOVERY_QR = 'DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1';
const PRESSABLE = 'style#react-aria-pressable-style';

mkdirSync(RESULTS, { recursive: true });

async function violations(page: Page): Promise<Violation[]> {
  await page.waitForTimeout(500); // The event comes in a later task.
  return page.evaluate(() => (window as unknown as { cspLog: Violation[] }).cspLog);
}

/** Writes one line for the record. The step "Show the record" of the workflow makes the table. */
async function record(page: Page, info: TestInfo, run: string): Promise<Violation[]> {
  const found = await violations(page);
  const chunks = await page.evaluate(() =>
    performance
      .getEntriesByType('resource')
      .map((entry) => entry.name.split('/').pop())
      .filter((name) => name?.endsWith('.js')),
  );
  const browser = `${info.project.name} ${page.context().browser()?.version()}`;
  appendFileSync(
    `${RESULTS}/record.jsonl`,
    `${JSON.stringify({ browser, run, violations: found, chunks })}\n`,
  );
  return found;
}

async function changePolicy(page: Page, change: (policy: string) => string): Promise<void> {
  await page.route(
    (url) => url.pathname === '/',
    async (route) => {
      const response = await route.fetch();
      const headers = response.headers();
      headers['content-security-policy'] = change(headers['content-security-policy']);
      await route.fulfill({ response, headers });
    },
  );
}

/** Permits the styles that were blocked until now, and nothing else, by their hash. */
async function permitStyles(page: Page): Promise<string> {
  const texts = new Set((await violations(page)).map((violation) => violation.text));
  const hashes = [...texts]
    .map((text) => `'sha256-${createHash('sha256').update(text).digest('base64')}'`)
    .join(' ');
  await changePolicy(page, (policy) =>
    policy.replace("style-src 'self'", `style-src 'self' ${hashes}`),
  );
  return hashes;
}

async function useDialogAndSelect(page: Page): Promise<void> {
  await page.getByTestId('dialog-open').click();
  await expect(page.getByTestId('dialog')).toBeVisible();
  await page.getByTestId('dialog-close').click();
  await expect(page.getByTestId('dialog')).toBeHidden();
  await page.getByTestId('select-open').click();
  const choice = page.getByTestId('select-second');
  const text = await choice.innerText();
  await choice.click();
  await expect(page.getByTestId('select-value')).toHaveText(text);
}

async function useForm(page: Page, code: string, kind: string): Promise<void> {
  const field = page.getByTestId('code');
  await field.fill(code);
  await page.getByTestId('show').click();
  await expect(field).toHaveAttribute('type', 'text');
  await page.getByTestId('submit').click();
  await expect(page.getByTestId('kind')).toHaveAttribute('data-kind', kind);
  await expect(field).toHaveValue('');
  await expect(field).toHaveAttribute('type', 'password');
}

async function switchLanguage(page: Page): Promise<void> {
  await expect(page.getByTestId('plural-1')).toHaveText('1 document');
  await page.getByTestId('lang-de').click();
  await expect(page.getByTestId('plural-1')).toHaveText('1 Dokument');
  await expect(page.getByTestId('plural-2')).toHaveText('2 Dokumente');
  await expect(page.locator('html')).toHaveAttribute('lang', 'de');
}

function decode(picture: string): string {
  return execFileSync('zbarimg', ['--quiet', '--raw', picture], { encoding: 'utf8' }).trim();
}

test('the server sends the policy of part 09', async ({ request }) => {
  const response = await request.get('/');
  expect(response.headers()['content-security-policy']).toBe(POLICY);
});

test('the listener hears planted violations', async ({ page }, info) => {
  await page.goto('/?part=react&plant');
  await expect(page.getByTestId('vault-form')).toBeVisible();
  const found = await record(page, info, 'planted: style element, innerHTML, new Function');
  const directives = found.map((violation) => violation.directive);
  expect.soft(await page.evaluate(() => 'trustedTypes' in window)).toBe(true);
  expect.soft(directives.some((name) => name.startsWith('style-src'))).toBe(true);
  expect.soft(directives).toContain('require-trusted-types-for');
  // new Function is refused by script-src or by Trusted Types, whichever the browser asks first.
  expect.soft(found.length).toBeGreaterThanOrEqual(3);
  const applied = await page.evaluate(() =>
    getComputedStyle(document.body).getPropertyValue('--planted'),
  );
  expect(applied).toBe('');
});

test('React with the vault code form', async ({ page }, info) => {
  const sent: string[] = [];
  page.on('request', (request) => sent.push(`${request.url()} ${request.postData() ?? ''}`));
  await page.goto('/?part=react');
  const address = page.url();
  await expect(page.getByTestId('vault-form')).toHaveAttribute('method', 'post');
  await expect(page.getByTestId('username')).toHaveAttribute('autocomplete', 'username');
  await expect(page.getByTestId('username')).toHaveAttribute('readonly', '');
  const field = page.getByTestId('code');
  await expect(field).toHaveAttribute('autocomplete', 'current-password');
  await expect(field).toHaveAttribute('spellcheck', 'false');
  await expect(field).toHaveAttribute('autocapitalize', 'characters');
  await expect(field).not.toHaveAttribute('maxlength');
  await useForm(page, VAULT_CODE, 'vaultCode');
  await useForm(page, RECOVERY_KEY.toLowerCase().replaceAll('-', ' '), 'recoveryKey');
  await useForm(page, VAULT_CODE.replace('FVAM', 'FVAN'), 'mistake');
  expect(await record(page, info, 'React')).toEqual([]);
  expect(page.url()).toBe(address);
  expect(sent.length).toBeGreaterThan(0);
  expect(sent.filter((text) => /24GK|FVAM|PKBN/i.test(text))).toEqual([]);
});

test('control: a screenshot of the test tool, no QR library', async ({
  page,
  browserName,
}, info) => {
  await page.goto('/?part=react');
  await expect(page.getByTestId('vault-form')).toBeVisible();
  expect(await violations(page)).toEqual([]);
  await page.getByTestId('submit').screenshot();
  const found = await record(page, info, 'Control: React, after a screenshot of the test tool');
  expect(found.length).toBe(browserName === 'webkit' ? 1 : 0);
});

test('Lingui with two languages', async ({ page }, info) => {
  await page.goto('/?part=lingui');
  await switchLanguage(page);
  expect(await record(page, info, 'Lingui')).toEqual([]);
});

test.describe('React Aria', () => {
  test('exact policy', async ({ page }, info) => {
    await page.goto('/?part=react-aria');
    await useDialogAndSelect(page);
    const found = await record(page, info, 'React Aria');
    expect(found.map((violation) => violation.element)).toEqual([PRESSABLE]);
    expect(found[0].source).toContain('/react-aria-');
    // Our own CSS does the work of the blocked style. Chromium gives the short form of the value.
    await expect(page.getByTestId('dialog-open')).toHaveCSS(
      'touch-action',
      /^(pan-x pan-y pinch-zoom|manipulation)$/,
    );
  });

  test('without Trusted Types', async ({ page }, info) => {
    await changePolicy(page, (policy) => policy.replace(TRUSTED_TYPES, ''));
    await page.goto('/?part=react-aria');
    await useDialogAndSelect(page);
    const found = await record(page, info, 'React Aria, no require-trusted-types-for');
    expect(found.map((violation) => violation.element)).toEqual([PRESSABLE]);
  });

  test('with the hash of its style in style-src', async ({ page }, info) => {
    await page.goto('/?part=react-aria');
    await useDialogAndSelect(page);
    const hashes = await permitStyles(page);
    await page.reload();
    await useDialogAndSelect(page);
    expect(await record(page, info, `React Aria, style-src with ${hashes}`)).toEqual([]);
  });

  test('exact policy and a placeholder element', async ({ page }, info) => {
    await page.goto('/?part=react-aria&placeholder');
    await useDialogAndSelect(page);
    expect(await record(page, info, 'React Aria, placeholder element')).toEqual([]);
  });

  test('exact policy, placeholder element, platform iPhone', async ({
    page,
    browserName,
  }, info) => {
    test.skip(browserName !== 'webkit', 'React Aria has a second style only for iOS');
    await page.addInitScript(() =>
      Object.defineProperty(Navigator.prototype, 'platform', { get: () => 'iPhone' }),
    );
    await page.goto('/?part=react-aria&placeholder');
    await useDialogAndSelect(page);
    const found = await record(page, info, 'React Aria, placeholder element, simulated iPhone');
    expect(found.length).toBeGreaterThan(0);
    expect(found.every((violation) => violation.source.includes('/react-aria-'))).toBe(true);
    const hashes = await permitStyles(page);
    await page.reload();
    await useDialogAndSelect(page);
    expect(
      await record(page, info, `React Aria, simulated iPhone, style-src with ${hashes}`),
    ).toEqual([]);
  });
});

for (const library of ['uqr', 'lean-qr']) {
  test(`${library} draws V10`, async ({ page, browserName }, info) => {
    await page.goto(`/?part=${library}`);
    const picture = `${RESULTS}/${library}-${browserName}.png`;
    const drawing = page.getByTestId(`qr-${library}`).locator('svg');
    await expect(drawing).toBeVisible();
    // Before the screenshot: the tool itself makes a violation in WebKit (see the control test).
    expect(await record(page, info, library)).toEqual([]);
    await drawing.screenshot({ path: picture });
    expect(decode(picture)).toBe(RECOVERY_QR);
    const box = await drawing.getAttribute('viewBox');
    console.log(`${library} in ${browserName}: viewBox ${box}, decoded ${RECOVERY_QR}`);
  });

  test(`${library} on a printed sheet`, async ({ page, browserName }) => {
    test.skip(browserName !== 'chromium', 'Only Chromium can make a PDF file');
    await page.goto(`/?part=${library}`);
    await expect(page.getByTestId(`qr-${library}`).locator('svg')).toBeVisible();
    const sheet = `${RESULTS}/TEST-sheet-${library}`;
    await page.pdf({ path: `${sheet}.pdf`, format: 'A4' });
    execFileSync('pdftoppm', ['-r', '150', '-png', '-singlefile', `${sheet}.pdf`, sheet]);
    expect(decode(`${sheet}.png`)).toBe(RECOVERY_QR);
  });
}

test('all libraries together in two languages', async ({ page }, info) => {
  await page.goto('/?part=all&placeholder');
  await useDialogAndSelect(page);
  await useForm(page, VAULT_CODE, 'vaultCode');
  await switchLanguage(page);
  await expect(page.getByTestId('dialog-open')).toHaveText('Dialog öffnen');
  await useDialogAndSelect(page);
  await useForm(page, RECOVERY_KEY, 'recoveryKey');
  await expect(page.getByTestId('qr-uqr').locator('svg')).toBeVisible();
  await expect(page.getByTestId('qr-lean-qr').locator('svg')).toBeVisible();
  expect(await record(page, info, 'All, placeholder element')).toEqual([]);
});
