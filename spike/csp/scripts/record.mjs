// Prints the record as Markdown: sizes of the chunks and violations of each run.
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { gzipSync } from 'node:zlib';

console.log('| File | Bytes | gzip |\n|---|---|---|');
for (const name of readdirSync('dist/assets').sort()) {
  const bytes = readFileSync(`dist/assets/${name}`);
  console.log(`| ${name} | ${bytes.length} | ${gzipSync(bytes).length} |`);
}

if (existsSync('results/record.jsonl')) {
  console.log('\n| Run | Browser | Violations | Cause | Loaded chunks |\n|---|---|---|---|---|');
  const rows = readFileSync('results/record.jsonl', 'utf8')
    .trim()
    .split('\n')
    .map((line) => {
      const { browser, run, violations, chunks } = JSON.parse(line);
      const causes = violations.map(({ directive, blocked, source, element, sample }) =>
        `${directive} ${blocked} ${source.split('/').pop()} ${element} ${sample}`
          .replaceAll('|', '/')
          .replaceAll(/\s+/g, ' '),
      );
      return `| ${run} | ${browser} | ${violations.length} | ${causes.join('<br>')} | ${chunks.join(' ')} |`;
    });
  console.log(rows.sort().join('\n'));
}
