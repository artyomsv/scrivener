# Spike 2: OCR numbers on scans

Trial code. It is never merged. The scans are private and are not in this repository.

Part of artyomsv/scrivener#54, artyomsv/scrivener#55 and artyomsv/scrivener#56.

## What was measured

- 40 printed `TEST-` pages of E02-01, scanned again. 15,787 digits, 4,994 of them in amounts, 1,210 in single boxes.
- **The scans come from the scan function of a phone, not from a flatbed scanner.** They have about 220 to 245 dpi. Page 27 is blurred. Pages 16, 20, 26 and 27 have a break through one line of text.
- Locked container of part 04, section 15.2: 4 CPU, 4 GiB, no swap, no network. One container at a time.
- Tesseract 5.5.0 and RapidOCR 3.10.1 at 216 dpi (the value of docling). EasyOCR 1.7.2 at 180 dpi, because it was killed at 4 GiB with 216 dpi.
- Machine: the local one of part 04, section 27.2; its details are in the private record. Other programs used 1.8 to 6.5 CPUs during the timed runs, so each time is an upper value.

## Time and memory (S2-3, S2-4)

Tesseract and RapidOCR: a warm-up, then 5 runs over 40 pages. Seconds per page, without the start of the program (13 to 17 s; EasyOCR 27 s).

| Engine | Median | Slowest run | Slowest page | Above 60 s | 24 s | Largest memory, folders included | 4 GiB |
|---|---|---|---|---|---|---|---|
| RapidOCR | 12.23 | 12.64 | 25.10 | none | pass | 1,698 MiB | pass |
| Tesseract | 13.36 | 15.57 | 29.53 | none | pass | 1,235 MiB | pass |
| EasyOCR, 1 run only | 32.71 | - | 45.35 | none | **fail** | 3,597 MiB | pass, but with file cache it touched the limit |

EasyOCR has no 5 timed runs. Its one run used 4,561 s of CPU time for 40 pages, so at least 28.5 s per page on 4 CPU, also on an empty machine.

| Engine | OCR | Layout | Tables |
|---|---|---|---|
| RapidOCR | 5.69 | 1.06 | 5.17 |
| Tesseract | 6.77 | 1.08 | 5.19 |
| EasyOCR | 25.37 | 1.20 | 5.81 |

Mean seconds per page. The table model costs as much as the OCR of RapidOCR, and only pages with a table pay for it.

## Digits (S2-5)

Per 1,000 digits. All 6 runs of RapidOCR gave the same text, and so did all 6 of Tesseract.

| Engine | Digits | Sample | Wrong | Missing | Extra |
|---|---|---|---|---|---|
| RapidOCR | all | 15,787 | 1.01 | 3.99 | 0.95 |
| | in amounts | 4,994 | 0.40 | 2.00 | 0.60 |
| | in single boxes | 1,210 | 0.00 | 0.83 | 0.00 |
| | all, without pages 16, 20, 26, 27 | 13,903 | 0.58 | 3.60 | 0.07 |
| | in amounts, without these pages | 4,437 | 0.00 | 2.03 | 0.00 |
| Tesseract | all | 15,787 | 10.45 | 13.87 | 13.68 |
| | in amounts | 4,994 | 11.21 | 0.80 | 0.60 |
| | in single boxes | 1,210 | 30.58 | 126.45 | 117.36 |
| | all, without pages 16, 20, 26, 27 | 13,903 | 9.06 | 12.73 | 13.74 |
| | in amounts, without these pages | 4,437 | 10.82 | 0.68 | 0.68 |
| EasyOCR | all | 15,787 | 0.38 | 136.57 | 0.89 |
| | in amounts | 4,994 | 0.00 | 75.29 | 0.20 |
| | in single boxes | 1,210 | 2.48 | 617.36 | 0.00 |
| | all, without pages 16, 20, 26, 27 | 13,903 | 0.14 | 120.41 | 1.01 |
| | in amounts, without these pages | 4,437 | 0.00 | 63.78 | 0.23 |

How the digits are compared: a text of an engine is put on its place on the page, and only the characters of one line are compared from left to right. So another reading order is not an error. A digit read as a letter counts as missing. The script first finds seven planted errors.

**Best engine: RapidOCR.** It is the fastest, passes both marks, and has 94 digit errors of all kinds against 600 (Tesseract) and 2,176 (EasyOCR). Tesseract reads 0 as 8, 6 or 9, and it does not read single boxes. EasyOCR leaves out text.

## Confidence limit of 80 (L28)

**No, it does not find the errors.**

| Engine | Wrong digits | With confidence 80 or more | Amounts not right | Not found by the limit | Right amounts marked for nothing |
|---|---|---|---|---|---|
| RapidOCR | 16 | 12 | 6 of 1,079 | 2, and 1 that was not read at all | 0 |
| Tesseract | 165 | 69 | 48 of 1,079 | 27 | 27 |
| EasyOCR | 6 | 3 | 110 of 1,079 | 9, and 75 that were not read at all | 440 |

For RapidOCR, over all 3,707 values: 39 are not right. The limit of 80 finds 11, 20 pass it, and 8 were not read at all. A limit of 95 finds 17 of the 39 and marks 47 right values for nothing. For amounts, 95 finds 5 of 6 and marks 15 right ones. Six wrong amounts are a small sample.

Proposal: 95 for amounts, and a check of the form. 11 of the 20 values that pass the limit have a letter or a strange sign inside of the number, most of them `θ` for 0. No limit finds a value that was not read, so a person must see an empty field.

RapidOCR has a step that turns single lines by 180 degrees. It looks like the cause of some lost lines: they come back as nonsense with a confidence of 60 to 75. Not verified: a run without this step (`rapidocr-no-turn`) is in the script but was not made.

## Text layer or OCR (part 05, section 6.1)

| Pages | Number | Choice of the rule | Right |
|---|---|---|---|
| `TEST-` pages with a text layer | 40 | text layer | yes |
| Official blank forms | 12 | text layer | yes |
| Scans | 40 | OCR | yes |
| Scans with a hidden text layer | 40 | OCR (hidden text above 5%) | yes |
| One turned page, with and without a text layer | 2 | text layer, OCR | yes |
| One empty page, with and without a scan | 2 | OCR | costs time for nothing, no wrong text |

No page was chosen wrong, so there is no reason in this set to change a value. The set does not test where the exact borders must be: the nearest real page to the border of 50 characters has 615, and the lowest share of usual signs is 99.47%. Each of the five tests found its planted page. New proposal: a page without text and without marks is found before OCR.

## Sizes (part 02, section 17)

| What | Median | Largest |
|---|---|---|
| Page image by the rule of section 6.3, scan (all as JPEG 85) | 328 kB | 440 kB |
| Page image by the rule, `TEST-` page with text layer | 359 kB | 534 kB |
| Page image by the rule, official form | 336 kB | 487 kB |
| Scan as PNG | 2,266 kB | 2,830 kB |
| Scan as JPEG 85 | 328 kB | 440 kB |
| Text with layout as JSON, RapidOCR | 13.3 kB | 41.8 kB |
| The same with Deflate | 4.2 kB | 11.1 kB |

The assumption of 300 kB per image is a little low: 330 to 360 kB is nearer. The 20 kB for text and layout are enough for the median page. No image is above 2 MB.

## Second OCR of the amounts

RapidOCR reads the amounts of a page with a text layer again in **0.57 s per page** (median of 5 runs, slowest run 0.71 s, slowest page 1.81 s; 1,025 amounts on 40 pages). All amounts agreed, and a planted difference was seen. Two ways with Tesseract were stopped before a result, because they cannot change the choice.

## Not measured

- 300 and 400 dpi from a flatbed scanner, and a plain photo.
- EasyOCR: 5 timed runs, and any run at 216 dpi with more memory.
- Real papers with other fonts, stamps or handwriting. All pages are made by one generator.
- Broken text layers of real programs. The faults are planted.
- gVisor, and two units at the same time.

## Added later: RapidOCR without the step that turns lines

`rapidocr-no-turn` was run 3 times. Digit errors: 39, against 94 with the step. Per 1,000 digits: 0.51 wrong, 1.27 missing, 0.70 extra; in amounts 0.20, 0.00 and 0.00. So the step loses lines, and the "Not verified" above is answered.

`signs.mjs` counts amounts with right digits and a wrong sign, which `compare.py` does not see: 5 of 1,025 with RapidOCR.

The times of these runs, and all final numbers, are in the record `docs/spikes/spike-2-ocr.md` on the branch `g0-spike-2-ocr`.
