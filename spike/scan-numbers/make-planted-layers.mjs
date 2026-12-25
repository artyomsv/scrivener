// A PDF with one page per planted fault of the text layer, to show that layer.py finds each one.
//   node make-planted-layers.mjs <out.pdf>
import { writeFileSync } from 'node:fs';

const LINE = 'TEST PAPER, NOT A REAL DOCUMENT 0.01 '; // 31 characters without spaces
const good = (n) => Array.from({ length: n }, (_, i) => `BT /F 10 Tf 60 ${780 - i * 14} Td (${LINE}) Tj ET`).join('\n');
const pages = [
  good(12), // nothing planted
  good(1), // fewer than 50 characters
  `${good(12)}\nBT /F 10 Tf 3 Tr 60 300 Td (${LINE}) Tj ET`, // invisible, about 8%
  `${good(12)}\nBT /F 10 Tf 0 Tr 900 300 Td (${LINE}) Tj ET`, // outside of the page
  `${good(12)}\nBT /F 1 Tf 60 300 Td (${LINE}) Tj ET`, // 1 point
  `${good(12)}\nBT /G 10 Tf 60 300 Td (aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa) Tj ET`, // no Unicode value, about 8%
  `q 595 0 0 600 0 0 cm /P Do Q\n${good(6)}`, // picture on 71% and 186 characters
];
const objects = ['<</Type/Catalog/Pages 2 0 R>>', ''];
const add = (text) => objects.push(text);
const font = add('<</Type/Font/Subtype/Type1/BaseFont/Helvetica/Encoding/WinAnsiEncoding>>');
const glyph = add('<</Length 28>>stream\n600 0 d0 0 0 500 700 re f    \nendstream');
const strange = add(`<</Type/Font/Subtype/Type3/FontBBox[0 0 600 700]/FontMatrix[.001 0 0 .001 0 0]/FirstChar 97/LastChar 97/Widths[600]/Encoding<</Differences[97/TESTsign]>>/CharProcs<</TESTsign ${glyph} 0 R>>/Resources<<>>>>`);
const picture = add('<</Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceGray/BitsPerComponent 8/Length 1>>stream\n\x99\nendstream');
const kids = pages.map((text) => {
  const content = add(`<</Length ${text.length}>>stream\n${text}\nendstream`);
  return add(`<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Contents ${content} 0 R/Resources<</Font<</F ${font} 0 R/G ${strange} 0 R>>/XObject<</P ${picture} 0 R>>>>>>`);
});
objects[1] = `<</Type/Pages/Count ${kids.length}/Kids[${kids.map((k) => `${k} 0 R`).join(' ')}]>>`;
let out = '%PDF-1.4\n';
const places = objects.map((text, i) => { const at = out.length; out += `${i + 1} 0 obj\n${text}\nendobj\n`; return at; });
const start = out.length;
out += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n${places.map((p) => `${String(p).padStart(10, '0')} 00000 n \n`).join('')}`;
writeFileSync(process.argv[2], Buffer.from(`${out}trailer<</Size ${objects.length + 1}/Root 1 0 R>>\nstartxref\n${start}\n%%EOF\n`, 'latin1'));
