import { check, expect, expectResult, shoot, test, V12 } from './base.mjs';

// The browser writes each violation to the console. The page checks itself with one planted violation.
test.use({ expectedErrors: [[/Content[- ]Security[- ]Policy|stylesheet|TrustedHTML/i], { option: true }] });

const addStyle = () => {
  const style = document.createElement('style');
  style.textContent = '#TEST{color:red}';
  document.documentElement.append(style);
};

test('test 5: 0 violations is PASSED', async ({ page }, info) => {
  await page.goto('csp.html');
  await check(page, V12);
  const text = await expectResult(page, 'PASSED', 'The page saw 0 violations.');
  expect(text).toContain('The list works (planted violation heard): yes');
  expect(text).toContain('CSP violations on this page: 0');
  await shoot(page, info, 'result-5-passed');
});

test('test 5: an empty field is FAILED', async ({ page }) => {
  await page.goto('csp.html');
  await page.locator('#submit').click();
  await expectResult(page, 'FAILED', 'no code came in. The field is empty.');
});

test('test 5: a planted violation is FAILED', async ({ page }, info) => {
  await page.goto('csp.html');
  await page.evaluate(addStyle);
  await page.evaluate(() => {
    try {
      document.createElement('p').innerHTML = '<b>TEST</b>';
    } catch {
      // The policy stops it.
    }
  });
  await check(page, V12);
  const text = await expectResult(page, 'FAILED', 'The page saw 2 violations.');
  expect(text).toContain('1. style-src-elem, blocked: inline');
  expect(text).toContain('2. require-trusted-types-for, blocked: trusted-types-sink');
  console.log(text);
  await shoot(page, info, 'result-5-failed');
});

test('test 5: an extension is counted but its address is not shown', async ({ page }) => {
  await page.goto('csp.html');
  await page.evaluate(() => {
    for (const scheme of ['chrome-extension', 'moz-extension', 'safari-web-extension']) {
      document.dispatchEvent(
        new SecurityPolicyViolationEvent('securitypolicyviolation', {
          bubbles: true,
          documentURI: location.href,
          violatedDirective: 'style-src-elem',
          effectiveDirective: 'style-src-elem',
          originalPolicy: '',
          disposition: 'enforce',
          statusCode: 0,
          blockedURI: 'inline',
          sourceFile: `${scheme}://TEST-secret-id/content.js`,
        }),
      );
    }
  });
  await check(page, V12);
  const text = await expectResult(page, 'FAILED', 'The page saw 3 violations.');
  expect(text).toContain('from: a browser extension');
  expect(text).not.toContain('TEST-secret-id');
});

test('test 5: a list that hears nothing is FAILED', async ({ page }) => {
  await page.addInitScript(() => {
    window.addEventListener('securitypolicyviolation', (event) => event.stopImmediatePropagation(), true);
  });
  await page.goto('csp.html');
  await check(page, V12);
  await expectResult(page, 'FAILED', 'The list does not work in this browser.');
});

test('a violation from before the list is known where the browser keeps it', async ({ page, browserName }) => {
  await page.route('**/csp.html', async (route) => {
    const response = await route.fetch();
    const body = (await response.text()).replace('<script src="csp-log.js">', '<style>p{color:red}</style>$&');
    await route.fulfill({ response, body });
  });
  await page.goto('csp.html');
  const list = await page.evaluate(async () => {
    await new Promise((done) => setTimeout(done, 500));
    return window.cspLog.all();
  });
  console.log(`${browserName}: ${list.length} early violations known`);
  if (browserName === 'chromium') expect(list.length).toBe(1);
});
