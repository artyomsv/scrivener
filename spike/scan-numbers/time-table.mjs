// Time per page of the runs of one setting: node time-table.mjs <folder> <name>
// Files: <name>-r0.jsonl is the warm-up, r1 to r5 are the timed runs. No digit is counted here.
import { existsSync, readFileSync } from 'node:fs';

const [folder, name] = process.argv.slice(2);
const median = (a) => [...a].sort((x, y) => x - y)[Math.floor(a.length / 2)];
const table = (p) => p.times.table_structure ?? 0;
const row = (...cells) => console.log(`| ${cells.join(' | ')} |`);
const timed = [];
row('Run', 'Seconds per page', 'OCR', 'Layout', 'Tables', 'Slowest page', 'Its table model', 'Page 10', 'Its table model', 'Pages above 60 s', 'Memory MiB', 'Other CPUs busy');
row(...Array(12).fill('---'));
for (let r = 0; r <= 5; r++) {
  const file = `${folder}/${name}-r${r}.jsonl`;
  const lines = existsSync(file) ? readFileSync(file, 'utf8').split('\n').filter((l) => l.startsWith('{')).map((l) => JSON.parse(l)) : [];
  const pages = lines.filter((l) => l.page), run = lines.find((l) => l.run);
  if (!run || pages.length !== 40) { row(`r${r}`, 'not complete, does not count', ...Array(10).fill('-')); process.exitCode = 1; continue; }
  const mean = (key) => (pages.reduce((n, p) => n + (p.times[key] ?? 0), 0) / 40).toFixed(2);
  const slow = pages.reduce((a, b) => (b.seconds > a.seconds ? b : a));
  const ten = pages.find((p) => p.page === 10);
  row(r ? `r${r}` : 'warm-up', run.s_per_page, mean('ocr'), mean('layout'), mean('table_structure'), `${slow.seconds} (page ${slow.page})`, table(slow), ten.seconds, table(ten), pages.filter((p) => p.seconds > 60).length, run.peak_mib.both, run.other_cpus_busy);
  if (r) timed.push({ run, slow });
}
if (timed.length) {
  const all = timed.map((t) => t.run.s_per_page);
  console.log(`\n${name}: ${timed.length} timed runs, median ${median(all)} s per page, slowest run ${Math.max(...all)}, slowest page ${Math.max(...timed.map((t) => t.slow.seconds))}`);
}
