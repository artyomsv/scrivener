import { test as base, expect } from '@playwright/test';

export { expect };
export const V12 = '000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM';
/** Vault code and recovery key of the same counting secret, so only the check group is different. */
export const V10 = '000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN';
export const PAGES = [
  './',
  'save.html',
  'fill.html',
  'replace.html',
  'replace-fill.html',
  'keys.html',
  'camera.html',
  'sheet.html',
  'csp.html',
];

/** The screenshot tool of WebKit adds a style, and the policy stops it. This is not a fault of the page. */
const SCREENSHOT = /^Refused to apply a stylesheet because its hash/;
const withScreenshot = new WeakSet();

/** Each test also proves: no error, no request to another place, nothing stored. */
export const test = base.extend({
  expectedErrors: [[], { option: true }],
  page: async ({ page, baseURL, expectedErrors }, use) => {
    const problems = [];
    const expected = (text) =>
      expectedErrors.some((pattern) => pattern.test(text)) ||
      (withScreenshot.has(page) && SCREENSHOT.test(text));
    const note = (text) => expected(text) || problems.push(text);
    page.on('pageerror', (error) => note(error.message));
    page.on('console', (message) => message.type() === 'error' && note(message.text()));
    page.on('request', (request) => {
      if (!request.url().startsWith(baseURL) || request.method() !== 'GET') {
        problems.push(`request: ${request.method()} ${request.url()}`);
      }
    });
    await use(page);
    // A skipped test has no page.
    if (page.url() !== 'about:blank') problems.push(...(await stored(page)));
    expect(problems).toEqual([]);
  },
});

export function stored(page) {
  return page.evaluate(async () => {
    const databases = (await indexedDB.databases?.()) ?? [];
    return [
      ...Object.keys(localStorage).map((name) => `localStorage: ${name}`),
      ...Object.keys(sessionStorage).map((name) => `sessionStorage: ${name}`),
      ...databases.map(({ name }) => `database: ${name}`),
      ...(document.cookie ? ['cookie'] : []),
    ];
  });
}

/** As a password app does it: the value changes and an event without a kind comes. */
export async function fillAsApp(page, value) {
  await page.locator('#code').evaluate((field, text) => {
    field.value = text;
    field.dispatchEvent(new Event('input', { bubbles: true }));
    field.dispatchEvent(new Event('change', { bubbles: true }));
  }, value);
}

export async function check(page, value) {
  await fillAsApp(page, value);
  await page.locator('#submit').click();
}

export async function expectResult(page, word, why) {
  await expect(page.locator('#verdict')).toHaveText(word);
  await expect(page.locator('#verdict')).toBeVisible();
  await expect(page.locator('#reason')).toContainText(why);
  const text = await page.locator('#result').textContent();
  expect(text).toContain(`Result: ${word}.`);
  expect(text).toContain(`Browser: ${await page.evaluate(() => navigator.userAgent)}`);
  return text;
}

/** Opens test 1, saves and gives the code. The page is then the one for filling in. */
export async function save(page) {
  await page.goto('save.html');
  const code = await page.locator('#shown').textContent();
  await page.locator('#submit').click();
  await page.waitForURL(/fill\.html#/);
  await expect(page.locator('#submit')).toBeVisible();
  return code;
}

/** Last step of a test: a screenshot in WebKit makes a violation of its own. */
export async function shoot(page, info, name) {
  withScreenshot.add(page);
  await page.screenshot({ path: `out/shots/${name}-${info.project.name}.png`, fullPage: true });
}

/** One changed character. */
export const spoil = (code) => (code.startsWith('0') ? '1' : '0') + code.slice(1);
