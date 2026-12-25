// The number tables of all finished runs: node table.mjs <folder with the runs> <folder with the counts>
import { existsSync, readFileSync, readdirSync } from 'node:fs';

const [runs, counts] = process.argv.slice(2);
const median = (list) => {
  const a = [...list].sort((x, y) => x - y);
  const half = a.length / 2;
  return a.length % 2 ? a[Math.floor(half)] : (a[half - 1] + a[half]) / 2;
};
const two = (n) => n.toFixed(2);
const engines = {};
for (const file of readdirSync(runs).filter((f) => f.endsWith('.jsonl'))) {
  const found = file.match(/^(.+-\d+)-r(\d)\.jsonl$/);
  if (!found) continue;
  const lines = readFileSync(`${runs}/${file}`, 'utf8').split('\n').filter((l) => l.startsWith('{')).map((l) => JSON.parse(l));
  const pages = lines.filter((l) => l.page), run = lines.find((l) => l.run);
  // A run without its last line was cut off. It does not count.
  if (!run || pages.length !== 40) { console.log(`${file}: not complete, left out`); continue; }
  (engines[found[1]] ??= []).push({ round: Number(found[2]), pages, run });
}
for (const [name, all] of Object.entries(engines)) {
  const timed = all.filter((r) => r.round > 0);
  const some = timed.length ? timed : all;
  const seconds = some.map((r) => r.run.s_per_page);
  const each = some.flatMap((r) => r.pages);
  const part = (key) => two(median(some.map((r) => r.pages.reduce((n, p) => n + (p.times[key] ?? 0), 0) / 40)));
  console.log(`${name} | ${timed.length ? `${timed.length} timed runs` : 'one pass only, not timed'} | s per page: median ${two(median(seconds))}, slowest run ${two(Math.max(...seconds))}, slowest page ${two(Math.max(...each.map((p) => p.seconds)))}, pages above 60 s: ${each.filter((p) => p.seconds > 60).length} | OCR ${part('ocr')}, layout ${part('layout')}, tables ${part('table_structure')} | largest memory MiB: ${Math.max(...all.map((r) => r.run.peak_mib.both))}, with kernel and file cache ${Math.max(...all.map((r) => r.run.kernel_peak_mib))} | other CPUs busy ${Math.min(...some.map((r) => r.run.other_cpus_busy))} to ${Math.max(...some.map((r) => r.run.other_cpus_busy))}`);
  const same = new Set(all.map((r) => JSON.stringify(r.pages.map((p) => p.cells.map((c) => c[0])))));
  if (all.length > 1) console.log(`  different texts in ${all.length} runs: ${same.size}`);
  const file = `${counts}/${name}-r0.count.json`;
  if (!existsSync(file)) continue;
  const { digits } = JSON.parse(readFileSync(file, 'utf8'));
  for (const pages of ['40 pages', 'without 16, 20, 26, 27', 'letter', 'table', 'form', 'small']) {
    for (const kind of ['all', 'amounts', 'box']) {
      const d = digits[pages]?.[kind];
      if (d?.digits) console.log(`  ${pages} | ${kind} | ${d.digits} | ${d.wrong_per_1000} | ${d.missing_per_1000} | ${d.extra_per_1000} | wrong ${d.wrong}, of these with confidence 80 or more ${d.wrong_conf_80_or_more}`);
    }
  }
}
