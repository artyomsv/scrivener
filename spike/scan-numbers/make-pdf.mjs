// Puts JPEG files into one PDF without a change of their bytes. The page is as wide as A4 minus the cut edges.
//   node make-pdf.mjs <folder with p001.jpg to p040.jpg> <out.pdf> [pixels cut from each edge]
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';

const [folder, out, cut = "34"] = process.argv.slice(2);
const CUT = Number(cut); // pixels cut from each edge before
const names = readdirSync(folder).filter((n) => /^p\d{3}\.jpg$/.test(n)).sort();

function size(jpeg) {
  for (let i = 2; i < jpeg.length;) {
    const kind = jpeg[i + 1];
    if (kind >= 0xc0 && kind <= 0xc2) return [jpeg.readUInt16BE(i + 7), jpeg.readUInt16BE(i + 5), jpeg[i + 9]];
    if (kind === 0xe1) throw new Error('the picture has metadata');
    i += 2 + jpeg.readUInt16BE(i + 2);
  }
  throw new Error('no size found');
}

const objects = [null, null, null];
const add = (head, body = null) => objects.push([head, body]) - 1;
const kids = names.map((name) => {
  const jpeg = readFileSync(`${folder}/${name}`);
  const [w, h, parts] = size(jpeg);
  const scale = 595.2756 / (w + 2 * CUT);
  const [pw, ph] = [w * scale, h * scale].map((v) => v.toFixed(3));
  const space = parts === 1 ? '/DeviceGray' : '/DeviceRGB';
  const picture = add(`<</Type/XObject/Subtype/Image/Width ${w}/Height ${h}/ColorSpace ${space}/BitsPerComponent 8/Filter/DCTDecode/Length ${jpeg.length}>>`, jpeg);
  const draw = Buffer.from(`q ${pw} 0 0 ${ph} 0 0 cm /P Do Q`);
  const content = add(`<</Length ${draw.length}>>`, draw);
  return add(`<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${pw} ${ph}]/Contents ${content} 0 R/Resources<</XObject<</P ${picture} 0 R>>>>>>`);
});
objects[1] = ['<</Type/Catalog/Pages 2 0 R>>', null];
objects[2] = [`<</Type/Pages/Count ${kids.length}/Kids[${kids.map((k) => `${k} 0 R`).join(' ')}]>>`, null];

const parts = [Buffer.from('%PDF-1.4\n%\xe2\xe3\n', 'latin1')];
let at = parts[0].length;
const places = [];
const write = (b) => { const x = Buffer.isBuffer(b) ? b : Buffer.from(b); parts.push(x); at += x.length; };
objects.slice(1).forEach(([head, body], i) => {
  places.push(at);
  write(`${i + 1} 0 obj\n${head}\n`);
  if (body) { write('stream\n'); write(body); write('\nendstream\n'); }
  write('endobj\n');
});
const start = at;
write(`xref\n0 ${objects.length}\n0000000000 65535 f \n${places.map((p) => `${String(p).padStart(10, '0')} 00000 n \n`).join('')}`);
write(`trailer<</Size ${objects.length}/Root 1 0 R>>\nstartxref\n${start}\n%%EOF\n`);
writeFileSync(out, Buffer.concat(parts));
console.log(`${names.length} pages, ${at} bytes`);
