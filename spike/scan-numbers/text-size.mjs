// E02-08: size of the text with layout of part 05, section 6.4, made from the output of an engine.
//   node text-size.mjs <run.jsonl>
// Real: text, places and confidence. Made up only: one block per paragraph with a fixed box, and the picture entry.
import { readFileSync } from 'node:fs';
import { deflateSync } from 'node:zlib';

const rows = readFileSync(process.argv[2], 'utf8').split('\n').filter((l) => l.startsWith('{"page"')).map((l) => JSON.parse(l));
const place = (v) => Number(Math.min(1, Math.max(0, v)).toFixed(4));
const pages = rows.map(({ page, cells, size, markdown }) => {
  const words = [];
  let text = '';
  for (const [line, confidence, ...c] of cells) {
    const [x0, x1] = [Math.min(c[0], c[2], c[4], c[6]), Math.max(c[0], c[2], c[4], c[6])];
    const [y0, y1] = [Math.min(c[1], c[3], c[5], c[7]), Math.max(c[1], c[3], c[5], c[7])];
    for (const m of line.matchAll(/\S+/g)) { // a line engine gives lines: its words share the line by length
      const at = (n) => place((x0 + ((x1 - x0) * n) / line.length) / size[0]);
      words.push([text.length + m.index, m[0].length, at(m.index), place(y0 / size[1]), at(m.index + m[0].length), place(y1 / size[1]), Math.round(confidence)]);
    }
    text += `${line}\n`;
  }
  const blocks = markdown.split('\n\n').map((b) => ({ kind: 'TEXT', start: 0, length: b.length, box: [0.1234, 0.1234, 0.6789, 0.2345] }));
  const image = { objectId: '00000000-0000-4000-8000-000000000001', type: 'image/jpeg', width: 1414, height: 2000, bytes: 300000, sha256: '0'.repeat(64) };
  return { page, source: 'OCR', turned: 0, text, image, words, blocks };
});
const show = (name, list) => { const s = [...list].sort((a, b) => a - b); console.log(`${name}: median ${(s[19] + s[20]) / 2}, largest ${s.at(-1)}`); };
show('text only, bytes', pages.map((p) => Buffer.byteLength(p.text)));
show('words', pages.map((p) => p.words.length));
show('one page as JSON, bytes', pages.map((p) => Buffer.byteLength(JSON.stringify(p))));
show('one page as JSON with Deflate, bytes', pages.map((p) => deflateSync(JSON.stringify(p)).length));
const all = Buffer.from(JSON.stringify({ format: 1, firstPage: 1, lastPage: 40, engine: { name: 'TEST', version: '0', languages: ['deu', 'eng'] }, pages }));
console.log(`40 pages in one page set: ${all.length} bytes, with Deflate ${deflateSync(all).length}, per page ${Math.round(deflateSync(all).length / 40)}`);
