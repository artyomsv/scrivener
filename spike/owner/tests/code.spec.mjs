import { check, expect, expectResult, fillAsApp, save, shoot, spoil, test, V10, V12 } from './base.mjs';

test('test 1: the saved code is PASSED', async ({ page }, info) => {
  const code = await save(page);
  expect(code).toMatch(/^([0-9A-HJKMNP-TV-Z]{4}-){8}[0-9A-HJKMNP-TV-Z]{4}$/);
  expect(page.url()).not.toContain(code.slice(0, 4));
  await expect(page.locator('#code')).toHaveValue('');
  await check(page, code);
  await expectResult(page, 'ONE QUESTION', 'Now answer the question.');
  await expect(page.locator('#copy-result')).toBeDisabled();
  await page.locator('#answer').selectOption('offered');
  const text = await expectResult(page, 'PASSED', 'The code is the one that you saved.');
  expect(text).toContain('Filled by: password app or browser');
  expect(text).toContain('Did the app offer to save: Yes, it asked me');
  expect(text).toContain('CSP violations on this page: 0');
  expect(text).not.toContain(code.slice(0, 9));
  // A second check keeps the answer.
  await check(page, code);
  await expectResult(page, 'PASSED', 'The code is the one that you saved.');
  await expect(page.locator('#code')).toHaveValue('');
  await shoot(page, info, 'result-1-passed');
});

test('test 1: wrong codes are FAILED', async ({ page }, info) => {
  const code = await save(page);
  const wrong = [
    ['', 'The field is empty.'],
    [spoil(code), 'There is a mistake in the code.'],
    [code.slice(0, -1), 'The code has 35 characters and not 36.'],
    [code.replace(/^./, 'U'), 'Group 1 has a wrong character.'],
    [V10, 'This is a recovery key, not a vault code.'],
    [V12, 'This is another code, not the one that you saved.'],
  ];
  for (const [value, why] of wrong) {
    await check(page, value);
    await expectResult(page, 'FAILED', why);
  }
  await shoot(page, info, 'result-1-failed');
});

test('test 1: a password app that puts in its own password is noticed', async ({ page }) => {
  await page.goto('save.html');
  const code = await page.locator('#shown').textContent();
  await fillAsApp(page, 'TEST-own-password');
  await page.locator('#submit').click();
  await expect(page.locator('#code-message')).toContainText('put in its own password');
  await expect(page.locator('#code')).toHaveValue(code);
  expect(page.url()).toContain('save.html');
});

test('test 1: typing and pasting are named', async ({ page, context, browserName }) => {
  if (browserName === 'chromium') await context.grantPermissions(['clipboard-read', 'clipboard-write']);
  await page.goto('fill.html');
  await expect(page.locator('#second-device')).toBeVisible();
  await page.locator('#code').pressSequentially(V12.toLowerCase());
  await page.locator('#submit').click();
  expect(await expectResult(page, 'PASSED', 'Compare the mark')).toContain('Filled by: typed');

  await page.goto('save.html');
  await page.locator('#copy-code').click();
  await expect(page.locator('#code-message')).toHaveText('Copied.');
  await page.locator('#submit').click();
  await page.waitForURL(/fill\.html#/);
  await page.locator('#code').click();
  await page.keyboard.press('ControlOrMeta+V');
  await page.locator('#submit').click();
  await page.locator('#answer').selectOption('hand');
  expect(await expectResult(page, 'PASSED', 'that you saved')).toContain('Filled by: pasted by hand');
  await page.locator('#copy-result').click();
  await expect(page.locator('#copy-message')).toHaveText('Copied.');
  if (browserName === 'chromium') {
    const copied = await page.evaluate(() => navigator.clipboard.readText());
    expect(copied).toBe(await page.locator('#result').textContent());
  }
});

test('the copy button says when it did not work', async ({ page }) => {
  await page.addInitScript(() => {
    Object.defineProperty(navigator, 'clipboard', { value: undefined });
  });
  await page.goto('fill.html');
  await check(page, V12);
  await page.locator('#copy-result').click();
  await expect(page.locator('#copy-message')).toContainText('Copy did not work.');
  const selected = await page.evaluate(() => getSelection().toString());
  expect(selected).toContain('Test 1, save and fill');
});

async function replaceCode(page) {
  const old = await save(page);
  await check(page, old);
  await page.locator('#next-link').click();
  await page.waitForURL(/replace\.html#old=/);
  const fresh = await page.locator('#shown').textContent();
  expect(fresh).not.toBe(old);
  await page.locator('#submit').click();
  await page.waitForURL(/replace-fill\.html#/);
  await expect(page.locator('#submit')).toBeVisible();
  return { old, fresh };
}

test('test 2: new, old and another code', async ({ page }, info) => {
  const { old, fresh } = await replaceCode(page);
  await check(page, old);
  expect(await expectResult(page, 'FAILED', 'The app gave the OLD code.')).toContain('Code: OLD');
  await shoot(page, info, 'result-2-old');
  await check(page, V12);
  await expectResult(page, 'FAILED', 'The app gave another code');
  await check(page, spoil(fresh));
  await expectResult(page, 'FAILED', 'There is a mistake in the code.');

  await check(page, fresh);
  await expectResult(page, 'ONE QUESTION', 'Now answer the question.');
  await expect(page.locator('#copy-result')).toBeDisabled();
  await shoot(page, info, 'result-2-question');
  await page.locator('#answer').selectOption('second');
  await expectResult(page, 'FAILED', 'there is a second entry');
  await page.locator('#answer').selectOption('hand');
  await expectResult(page, 'FAILED', 'it did not change the entry');
  await page.locator('#answer').selectOption('changed');
  expect(await expectResult(page, 'PASSED', 'The app gave the NEW code.')).toContain('did not ask');
  await shoot(page, info, 'result-2-new');
});

test('test 2 alone: it first asks for the code of test 1', async ({ page }) => {
  await page.goto('replace.html');
  await check(page, spoil(V12));
  await expect(page.locator('#message')).toContainText('do test 1 first');
  await check(page, V12);
  await expect(page.locator('#shown')).toBeVisible();
  await expect(page.locator('#code')).toHaveAttribute('autocomplete', 'new-password');
  await page.goto('replace-fill.html');
  await expect(page.locator('#start-again')).toBeVisible();
});
