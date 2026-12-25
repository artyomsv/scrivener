// Amounts with a wrong sign: is each known amount, with its point and its group signs, in the text of its page?
// compare.py looks at digits and at the point only, so it does not see "279:446.20".
//   node signs.mjs <truth.json> <run.jsonl> [...]
import { readFileSync } from 'node:fs';

const AMOUNT = /(?<![\d'.])\d[\d']*\.\d\d(?![\d'.])/g;
const plain = (t) => t.replace(/[’‘`´]/g, "'");
const count = (text) => {
  const all = new Map();
  for (const a of plain(text).match(AMOUNT) ?? []) all.set(a, (all.get(a) ?? 0) + 1);
  return all;
};
function lost(knownText, readText) {
  const known = count(knownText), read = count(readText), out = [];
  for (const [a, n] of known) for (let i = read.get(a) ?? 0; i < n; i++) out.push(a);
  return out;
}
if (lost("0.01 279'446.20", '0.01 279:446.20').length !== 1 || lost("1.00 2’000.00", "2'000.00 1.00").length) {
  throw new Error('the planted wrong sign was not found, or a right amount was refused');
}
const [truth, ...runs] = process.argv.slice(2);
const pages = JSON.parse(readFileSync(truth, 'utf8'));
for (const file of runs) {
  const read = new Map(readFileSync(file, 'utf8').split('\n').filter((l) => l.startsWith('{"page"')).map((l) => JSON.parse(l)).map((p) => [p.page, p]));
  let total = 0;
  const bad = [];
  for (const page of pages) {
    // Words are one after the other in chars; a space between them keeps two numbers apart.
    const text = page.cells.map((cell) => {
      let at = 0;
      return cell.words.map((n) => cell.chars.slice(at, at += n).map((c) => c[0]).join('')).join(' ');
    }).join('\n');
    for (const n of count(text).values()) total += n;
    const lines = read.get(page.page).cells;
    for (const amount of lost(text, lines.map((c) => c[0]).join('\n'))) {
      const digits = amount.replace(/\D/g, '');
      const like = lines.find((c) => c[0].replace(/\D/g, '').includes(digits) && digits.length > 3);
      bad.push([page.page, amount, like ? `sign, confidence ${like[1]}: ${plain(like[0]).slice(0, 60)}` : 'other']);
    }
  }
  console.log(`${file.split(/[\\/]/).pop()}: ${total} amounts, not in the text ${bad.length}, of these with right digits and a wrong sign ${bad.filter((b) => b[2] !== 'other').length}`);
  for (const b of bad.slice(0, 40)) console.log('  ', ...b);
}
