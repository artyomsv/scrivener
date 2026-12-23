# Spike 2: TEST- pages, known text and hostile files

Throwaway code of E02-01, never merged. Plan: part 04, section 27. Rules for test data: part 10, section 3.

## Make the pages

Linux x86_64 with Python 3.12 or 3.14:

```bash
python3 -m venv /tmp/venv
/tmp/venv/bin/pip install --require-hashes --only-binary :all: --no-deps -r requirements.lock
/tmp/venv/bin/python make_pages.py --out out --hostile
```

| Option | Default | Meaning |
|---|---|---|
| `--out` | - | New or empty folder |
| `--sets` | `5,40,200` | Numbers of pages, 1 to 200. `--sets 5` is quick |
| `--seed` | `1` | Another seed gives other pages |
| `--dpi` | `300` | Of the pictures. For the test with 400 dpi use `--dpi 400` |
| `--marker` | none | One more line on each page, for example `CANARY-SPIKE2` |
| `--hostile` | off | Also writes the hostile files |

Page n is the same page in each set and in each run with the same seed and marker.

Another spike branch gets this folder without a merge: `git checkout origin/spike-2-pages -- spike/pages`. Do not keep the made files in Git or in an artifact with the hostile set.

## Folder

| Path | Content |
|---|---|
| `manifest.json` | Seed, versions, and for each file its size, SHA-256, number of pages and names of the known texts in page order |
| `truth/p001.txt` | Known text of page 1: UTF-8, NFC, one row per line, cells of a table row with a tab between them |
| `truth/p001.json` | The same text by cell: size, `box` in points from the top left corner of the upright page (x0, y0, x1, y1), and each number with its kind |
| `scans/p001.jpg` | Page 1 as a grey JPEG, quality 60 |
| `sets/s5-text.pdf` | Text layer only. Also `s40`, `s200` |
| `sets/s5-scan.pdf` | The pictures only, no text layer |
| `sets/s5-mixed.pdf` | Odd pages with text layer, even pages as a picture |
| `single/turned-text.pdf`, `turned-scan.pdf` | Page 2, turned clockwise by 90 degrees: with `/Rotate`, and with turned pixels |
| `single/empty-text.pdf`, `empty-scan.pdf` | One empty page. Known text: `truth/empty.txt` with 0 bytes |
| `hostile/password.pdf` | Opens only with `TEST-password` (RC4, 128 bit) |
| `hostile/cut.pdf` | The first half of `s5-text.pdf` |
| `hostile/large-picture.png` | 30,000 x 30,000 pixels with 1 bit |
| `hostile/pages-201.pdf` | One page more than L12 |
| `hostile/eicar.txt` | The EICAR test text. Never commit or upload it |

With the default options and `--hostile`, `(cd out && sha256sum -c ../expected.sha256)` shows if your files are the same as those of CI.

Page types in turn: letter, table, form with single digits in boxes, small print in two columns. Fonts in turn: DejaVu Sans, Serif and Mono.

## Kinds of numbers

| Kind | Example | Use |
|---|---|---|
| `amount` | CHF 0.01 | Only 0.00 and 0.01, by the rule for test data |
| `decimal` | 12'345.67 | No money, but the form of an amount and all digits. **Use this kind too for "digits in amounts"**: 0 and 1 alone prove little |
| `reference` | TEST-04711 | Made-up numbers |
| `date` | 1970-01-01, 01.01.1970 | Only this day |
| `count` | 4711 | All others, also the digits in boxes (`comb`) |

## Official blank forms

`./load-forms.sh <folder>` loads the forms of `official-forms.txt` and checks each hash. They are not in Git.

## Limits

- The pictures are clean: no noise, no fold, no shadow, not crooked. An engine reads them better than a real scan. The printed and scanned pages of E02-02 are the real test.
- `s200-scan.pdf` has 111 MB and `s200-mixed.pdf` 68 MB. Both are over L11 (50 MB), so they are for the OCR tools and not for an upload. L11 and L12 together leave 250 KB per page; a grey page with 300 dpi and quality 60 has about 556 KB here.
- `pypdfium2` 5.15.2 gives the rows of `turned-text.pdf` in another order than on the upright page. All characters are there. Compare this page by numbers or characters, not by order.
- An empty page cannot show the TEST line. The line is in the title of the PDF file.
- Same bytes are only promised for the versions in `requirements.lock`. `large-picture.png` also needs the zlib of the machine to pack in the same way.
