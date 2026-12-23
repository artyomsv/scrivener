// Runs the page in the three browsers of Playwright. Writes the keys that each browser made to
// out/browser-<name>.json. The Java program compares them with its own keys.
import { readFile, writeFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { release } from 'node:os';
import { chromium, firefox, webkit } from 'playwright';

const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const V12 = '000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM';
const FILES = { '/': 'text/html', '/vault-code.js': 'text/javascript', '/page.js': 'text/javascript' };

// Entered texts of part 01, section 7.2, with the answer that must come.
const ENTERED = [
  [V12, 'VAULT_CODE'],
  ['000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN', 'RECOVERY_KEY'],
  [V12.toLowerCase(), 'VAULT_CODE'],
  [` ${V12.replaceAll('-', ' ')}\n`, 'VAULT_CODE'],
  [V12.replaceAll('0', 'O').replaceAll('1', 'I'), 'VAULT_CODE'],
  [V12.replaceAll('0', 'o').replaceAll('1', 'l'), 'VAULT_CODE'],
  [V12.replace('E209', 'E2U9'), 'character'],
  [V12.slice(0, 39), 'check group missing'],
  [V12.slice(0, -1), 'length'],
  [`${V12}0`, 'length'],
  ['', 'length'],
  [V12.replace('40R4-0M30', '0M30-40R4'), 'check group'],
];

const rows = JSON.parse(await readFile('../out/java.json', 'utf8'));
const { version } = JSON.parse(await readFile('node_modules/playwright/package.json', 'utf8'));
console.log(`Node ${process.version}, Playwright ${version}, ${process.platform} ${release()} ${process.arch}`);

const server = createServer(async (request, response) => {
  const type = FILES[request.url];
  if (request.method !== 'GET' || !type) {
    response.writeHead(404).end();
    return;
  }
  const name = request.url === '/' ? 'index.html' : request.url.slice(1);
  response.writeHead(200, { 'content-type': `${type}; charset=utf-8` }).end(await readFile(name));
});
await new Promise((done) => server.listen(0, 'localhost', done));
const address = `http://localhost:${server.address().port}/`;

function mustBe(what, expected, actual) {
  if (JSON.stringify(expected) !== JSON.stringify(actual)) {
    throw new Error(`${what}: expected ${JSON.stringify(expected)}, got ${JSON.stringify(actual)}`);
  }
}

// All codes that differ from the given one in exactly one character.
function changedCodes(code) {
  return [...code].flatMap((old, index) =>
    old === '-'
      ? []
      : [...ALPHABET].filter((other) => other !== old).map((other) => code.slice(0, index) + other + code.slice(index + 1)),
  );
}

async function compareByHand(page, code) {
  mustBe('Field after the load', '', await page.inputValue('#code'));
  await page.fill('#code', code);
  await page.click('button');
  await page.waitForFunction(() => document.querySelector('#result').textContent !== '');
  return page.textContent('#result');
}

function deriveAll(page) {
  return page.evaluate(async (list) => {
    const keys = {};
    for (const { name, code, vaultId, methodId } of list) {
      const { unlockKey, publicKey } = await deriveKeys(code, vaultId, methodId);
      keys[name] = { unlockKey, publicKey };
    }
    return keys;
  }, rows);
}

function answers(page, codes) {
  return page.evaluate(async (list) => {
    const all = [];
    for (const code of list) {
      const read = await readCode(code);
      all.push(read.refused ?? read.kind);
    }
    return all;
  }, codes);
}

function differences(first, second) {
  return rows.flatMap(({ name }) =>
    ['unlockKey', 'publicKey']
      .filter((key) => !/^[0-9a-f]{64}$/.test(first[name][key]) || first[name][key] !== second[name][key])
      .map((key) => `${name} ${key}`),
  );
}

async function runIn(type) {
  const browser = await type.launch();
  try {
    const label = `${type.name()} ${browser.version()}`;
    const page = await browser.newPage();
    const problems = [];
    page.on('pageerror', (error) => problems.push(error.message));
    page.on('console', (message) => message.type() === 'error' && problems.push(message.text()));
    // A browser may ask for an icon. The server has none, and the policy of the page refuses it.
    await page.route('**/favicon.ico', (route) => route.fulfill({ status: 204 }));

    await page.goto(address);
    console.log(`${label}: ${await page.evaluate(() => navigator.userAgent)}`);
    mustBe('V12 in the form', 'SAME: unlock key and public key', await compareByHand(page, V12));
    const firstLoad = await deriveAll(page);

    await page.reload();
    mustBe('V12 in the form after the reload', 'SAME: unlock key and public key', await compareByHand(page, V12));
    const afterReload = await deriveAll(page);
    mustBe('Keys after the reload', [], differences(firstLoad, afterReload));
    for (const { name } of rows) {
      for (const key of ['unlockKey', 'publicKey']) {
        const planted = structuredClone(afterReload);
        planted[name][key] = planted[name][key].replace(/.$/, (last) => (last === '0' ? '1' : '0'));
        mustBe('Planted fault in the keys', [`${name} ${key}`], differences(firstLoad, planted));
      }
    }
    console.log(`${label}: V12 and ${rows.length - 1} random codes give the same keys after a reload`);

    mustBe(
      'Entered texts',
      ENTERED.map(([, answer]) => answer),
      await answers(page, ENTERED.map(([text]) => text)),
    );
    const wrong = [
      ...changedCodes(V12),
      ...rows.slice(1).map(({ code }, index) => {
        const all = changedCodes(code);
        return all[(index * 37) % all.length];
      }),
    ];
    const accepted = (list) => list.filter((answer) => answer !== 'check group').length;
    mustBe('Changed codes that are not refused', 0, accepted(await answers(page, wrong)));
    // Planted fault: the last code in the list is not changed.
    mustBe('Planted unchanged code', 1, accepted(await answers(page, [...wrong, V12])));
    mustBe('One changed character in the form', 'REFUSED: check group', await compareByHand(page, `1${V12.slice(1)}`));
    console.log(`${label}: ${wrong.length} codes with one changed character are refused by the check group`);

    mustBe('Errors in the page', [], problems);
    const result = { browser: label, firstLoad, afterReload };
    await writeFile(`../out/browser-${type.name()}.json`, JSON.stringify(result, null, 2));
  } finally {
    await browser.close();
  }
}

for (const type of [chromium, firefox, webkit]) {
  try {
    await runIn(type);
  } catch (error) {
    console.error(`FAILED ${type.name()}: ${error.message}`);
    process.exitCode = 1;
  }
}
server.close();
