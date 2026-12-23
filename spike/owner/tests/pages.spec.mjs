import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, PAGES, shoot, stored, test } from './base.mjs';
import { pathOf, V10 } from './qr.mjs';

const site = join(import.meta.dirname, '../site');
const root = join(import.meta.dirname, '../../..');

test('each page has the policy of part 09 and noindex', async ({ page }) => {
  await page.goto('./');
  const spec = readFileSync(join(root, 'docs/spec/09-build-deploy-operate.md'), 'utf8');
  const policy = spec.match(/^\| `Content-Security-Policy` \| `([^`]+)`/m)[1];
  // A browser ignores frame-ancestors in a meta element.
  const inMeta = policy.replace("frame-ancestors 'none'; ", '');
  expect(inMeta).not.toBe(policy);
  const files = readdirSync(site).filter((name) => name.endsWith('.html'));
  expect(files.length).toBe(PAGES.length);
  for (const name of files) {
    const html = readFileSync(join(site, name), 'utf8');
    expect(html, name).toContain(`<meta http-equiv="Content-Security-Policy" content="${inMeta}" />`);
    expect(html, name).toContain('<meta name="robots" content="noindex" />');
    expect(html, name).not.toMatch(/(src|href)="(\/|https?:)/);
  }
});

test('the colours are an exact copy', async ({ page }) => {
  await page.goto('./');
  const tokens = (path) => readFileSync(path, 'utf8');
  expect(tokens(join(site, 'tokens.css'))).toBe(tokens(join(root, 'design/brand/tokens.css')));
});

for (const address of PAGES) {
  test(`${address} fits and has 0 violations`, async ({ page }, info) => {
    await page.goto(address);
    await expect(page.locator('h1')).toBeVisible();
    await page.waitForLoadState('networkidle');
    expect(await page.evaluate(() => window.cspLog.all())).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await shoot(page, info, `page-${address.replace(/\W|html/g, '') || 'start'}`);
  });
}

test('the start page leads to each test', async ({ page }) => {
  await page.goto('./');
  const links = await page.locator('a.button').evaluateAll((all) => all.map((link) => link.getAttribute('href')));
  for (const link of links) {
    await page.goto('./');
    await page.locator(`a.button[href="${link}"]`).click();
    await page.waitForURL(`**/scrivener/${link}`);
    await page.locator('.back').click();
    await page.waitForURL('**/scrivener/');
  }
  expect(links.length).toBe(7);
});

test('the sheet shows V10', async ({ page, browserName }, info) => {
  await page.goto('sheet.html');
  expect(await page.locator('#qr-path').getAttribute('d')).toBe(pathOf(V10));
  expect(pathOf(V10.replace('PKBN', 'PKBM'))).not.toBe(pathOf(V10));
  await expect(page.locator('h1')).toHaveText('TEST sheet');
  if (browserName === 'chromium' && info.project.name.endsWith('1280')) {
    await page.pdf({ path: 'out/shots/sheet.pdf', format: 'A4', printBackground: true });
  }
});

test('the guard for storage finds a planted entry', async ({ page }) => {
  await page.goto('./');
  await page.evaluate(() => localStorage.setItem('TEST-planted', '1'));
  expect(await stored(page)).toEqual(['localStorage: TEST-planted']);
  await page.evaluate(() => localStorage.clear());
});
