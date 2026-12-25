# Spike 2: OCR on scanned pages

Measured on 25.12.2026. Plan: [part 04, section 27](../spec/04-jobs-and-sandbox.md#27-spike-2-plan) and [part 10, section 19.2](../spec/10-testing-and-quality.md#192-spike-2-ocr-in-a-locked-sandbox).

This page answers S2-3, S2-4 for `OCR`, and S2-5. It also has the text layer rules, the sizes of page images and text, and the second OCR of amounts. The other questions of spike 2 are not on this page.

**Question:** which OCR engine reads German scans best, and is it fast and small enough for the locked sandbox?

**Answer: RapidOCR, without its step that turns single lines (`use_cls` off).** It has the fewest digit errors. RapidOCR passes the marks of 24 s per page and 4 GiB. On an empty GitHub machine the chosen setting needs 7.21 s per page, and no page took more than 11.11 s. On a busy local machine single pages took more than 60 s, see "Slow pages".

## Set-up

| Point | Value |
|---|---|
| Pages | 40 printed `TEST-` pages of E02-01, scanned again: letters, tables, forms and small print |
| Sample | 15,787 digits: 4,994 in amounts, 1,210 in single boxes |
| Scans | **Made with the scan function of a phone, not with a flat scanner.** About 220 to 245 dpi. Page 27 is blurred. Pages 16, 20, 26 and 27 have a break through one line of text |
| Container | The settings of part 04, section 15.2: 4 CPU, 4 GiB, no swap, no network. One measuring container at a time. A small helper container sometimes ran next to it for a moment |
| Machine | A local computer with Docker 29.8.0 (28 logical CPUs, 39 GB for Docker). Not the target host, and not CI |
| Versions | docling 2.159.2, RapidOCR 3.10.1 with ONNX Runtime 1.32.0, Tesseract 5.5.0, EasyOCR 1.7.2 with PyTorch 2.16.0 for CPU |
| Picture size | 216 dpi, the value of docling. EasyOCR 180 dpi, because it was killed at 4 GiB with 216 dpi |

The scripts and more tables are in artyomsv/scrivener#912. It is trial code and is never merged. The scans are private.

## Time on an empty machine (S2-3)

[Run](https://github.com/artyomsv/scrivener/actions/runs/51848870998) of 25.12.2026 (UTC) on GitHub machines: 4 CPUs (Intel Xeon 6975P-C), 16 GB, Docker 28.0.4, no other work. The same container settings. One warm-up and 5 timed runs for each setting, each setting on its own machine.

**These numbers are for the time only, not for the digits.** The private scans never leave the local machine. The pages here are pictures of the same 40 `TEST-` pages, made with 230 dpi and without a text layer. They are cleaner than a scan.

| Engine | Median, seconds per page | Slowest run | Slowest page | Page 10 | Table model of page 10 | Pages above 60 s | Largest memory | 24 s | 4 GiB |
|---|---|---|---|---|---|---|---|---|---|
| **RapidOCR, `use_cls` off** | 7.21 | 7.27 | 11.11 | 9.72 to 10.12 | 5.78 to 6.00 | 0 | 1,699 MiB | pass | pass |
| RapidOCR | 7.67 | 7.84 | 11.72 | 10.31 to 10.98 | 5.59 to 6.06 | 0 | 1,854 MiB | pass | pass |

Memory folders are included, and the warm-up counts for the memory. Without the turning step RapidOCR is a little faster, not slower.

## Time on a local machine with scans (S2-3)

One warm-up, then the timed runs over all 40 pages. Seconds per page, without the start of the program (13 to 27 s).

| Engine | Timed runs | CPUs used by other programs | Median | Slowest run | Slowest page | Pages above 60 s | 24 s |
|---|---|---|---|---|---|---|---|
| RapidOCR | 5 | 1.8 to 1.9 | 12.23 | 12.64 | 25.10 | 0 | pass |
| **RapidOCR, `use_cls` off** | 2 | 5.9 and 8.1 | 18.74 and 20.81 | 20.81 | **153.52** | **1** | pass |
| RapidOCR, control run | 1 | 4.9 | 16.44 | - | 32.22 | 0 | pass |
| Tesseract | 5 | 1.8 to 6.5 | 13.36 | 15.57 | 29.53 | 0 | pass |
| EasyOCR | 1, no warm-up | 1.9 | 32.71 | - | 45.35 | 0 | **fail** |

- All times are upper values, because other programs ran at the same time.
- EasyOCR has no 5 timed runs. Its one run used 4,561 s of CPU time for 40 pages. That is at least 28.5 s per page on 4 CPUs of this machine, also without other work. The GitHub machine is faster, and EasyOCR was not timed there, so it could pass 24 s on such a machine. This does not change the choice: EasyOCR leaves out 137 of 1,000 digits.
- Where the time goes, mean seconds per page:

| Engine | OCR | Layout | Tables |
|---|---|---|---|
| RapidOCR, 5 runs | 5.69 | 1.06 | 5.17 |
| Tesseract, 5 runs | 6.77 | 1.08 | 5.19 |
| EasyOCR, 1 run | 25.37 | 1.20 | 5.81 |

### Slow pages

- The setting without the turning step has one more pass, the first one. It counts as the warm-up: 25.79 s per page, 3 pages above 60 s, and 8.1 CPUs used by other programs.
- In a timed run, page 10 took 153.52 s. The table model used 114.5 s of it. In the other timed run and in the 5 runs with the first setting, no page took more than 60 s.
- The layout and table steps are the same in both settings, and they became slower too. On the empty machine page 10 took max 10.12 s in 6 runs with the chosen setting, and no page came near 60 s. The scan of page 10 took 29 and 31 s in the other two local passes. So the setting is not the cause. **The load is the likely cause.** Nobody made the slow page again on purpose.
- 60 s is the stop sign of the plan. It is not reached on an empty machine. But 153 s is above the time limit for a page (L46, 120 s). So on a host with much other work, a good page can fail.

## Memory (S2-4, only `OCR` with 40 pages)

On the local machine with scans. The runs on the empty machine have their own column above.

| Engine | Largest memory, memory folders included | 4 GiB |
|---|---|---|
| RapidOCR | 1,698 MiB | pass |
| **RapidOCR, `use_cls` off** | 1,679 MiB | pass |
| Tesseract | 1,235 MiB | pass |
| EasyOCR at 180 dpi | 3,597 MiB; with the file cache it touched the limit | pass, but only just |

## Digits (S2-5)

Errors per 1,000 digits. Each pass of the same setting gave the same text: 6 for RapidOCR, 6 for Tesseract, 3 for `use_cls` off.

| Engine | Digits | Sample | Wrong | Missing | Extra |
|---|---|---|---|---|---|
| **RapidOCR, `use_cls` off** | all | 15,787 | 0.51 | 1.27 | 0.70 |
| | in amounts | 4,994 | 0.20 | 0.00 | 0.00 |
| | in single boxes | 1,210 | 0.00 | 0.83 | 0.00 |
| | all, without pages 16, 20, 26, 27 | 13,903 | 0.07 | 0.58 | 0.00 |
| RapidOCR | all | 15,787 | 1.01 | 3.99 | 0.95 |
| | in amounts | 4,994 | 0.40 | 2.00 | 0.60 |
| | in single boxes | 1,210 | 0.00 | 0.83 | 0.00 |
| | all, without pages 16, 20, 26, 27 | 13,903 | 0.58 | 3.60 | 0.07 |
| Tesseract | all | 15,787 | 10.45 | 13.87 | 13.68 |
| | in amounts | 4,994 | 11.21 | 0.80 | 0.60 |
| | in single boxes | 1,210 | 30.58 | 126.45 | 117.36 |
| | all, without pages 16, 20, 26, 27 | 13,903 | 9.06 | 12.73 | 13.74 |
| EasyOCR | all | 15,787 | 0.38 | 136.57 | 0.89 |
| | in amounts | 4,994 | 0.00 | 75.29 | 0.20 |
| | in single boxes | 1,210 | 2.48 | 617.36 | 0.00 |
| | all, without pages 16, 20, 26, 27 | 13,903 | 0.14 | 120.41 | 1.01 |

- **Digit errors of all kinds:** RapidOCR with `use_cls` off 39, RapidOCR 94, Tesseract 600, EasyOCR 2,176.
- **How they are compared:** each text of an engine is put on its place on the page. Only the characters of one line are compared, from left to right. So another reading order is no error. A digit that is read as a letter counts as missing. The script first finds seven planted errors.
- **Signs are counted apart.** Of 1,025 amounts with a point, 5 have the right digits and a wrong sign with RapidOCR, in both settings. In 4 of them only the `'` is missing, so the amount is still right. One was read as `279:446.20`, with a confidence of 98.

## Confidence (L28)

**The limit of 80 does not find the errors.** Values that are not right, by the lowest confidence of their digits:

| Engine | Values | Not right | Below 80 | 80 or more | Nothing read | Right, but below 80 |
|---|---|---|---|---|---|---|
| RapidOCR, `use_cls` off, all values | 3,707 | 23 | 5 | 16 | 2 | 9 |
| the same, only amounts | 1,079 | 2 | 0 | 2 | 0 | 0 |
| RapidOCR, all values | 3,707 | 39 | 11 | 20 | 8 | 13 |
| the same, only amounts | 1,079 | 6 | 3 | 2 | 1 | 0 |
| Tesseract, only amounts | 1,079 | 48 | 21 | 27 | 0 | 27 |
| EasyOCR, only amounts | 1,079 | 110 | 26 | 9 | 75 | 440 |

Wrong digits with a confidence of 80 or more: RapidOCR with `use_cls` off 5 of 8, RapidOCR 12 of 16, Tesseract 69 of 165, EasyOCR 3 of 6.

- **A limit of 95 for amounts** finds both wrong amounts of the chosen setting and marks 16 right ones for nothing. With the first setting it finds 5 of 6 and marks 15.
- **A check of the form** finds what the confidence does not: `279:446.20`, and 8 of the 16 values above, for example `θ` for 0.
- No limit finds a value that was not read.

## Text layer or OCR (part 05, section 6.1)

| Pages | Number | Choice of the rule | Right |
|---|---|---|---|
| `TEST-` pages with a text layer | 40 | text layer | yes |
| Official blank forms | 12 | text layer | yes |
| Scans | 40 | OCR | yes |
| Scans with a hidden text layer | 40 | OCR: hidden text is above 5% | yes |
| One turned page, with a text layer and as a scan | 2 | text layer; OCR | yes |
| One empty page, with and without a scan | 2 | OCR | costs time for nothing, but gives no wrong text |

Each of the five tests found its planted page. No page was chosen wrong, so the values stay. The sets do not show where the exact borders must be: the real page with the least text has 615 characters, and the lowest share of usual signs is 99.47%.

## Sizes (part 02, section 17)

| What | Median | Largest |
|---|---|---|
| Page image by the rule of part 05, section 6.3: scan (always JPEG 85) | 328 kB | 440 kB |
| The same: `TEST-` page with a text layer | 359 kB | 534 kB |
| The same: official form | 336 kB | 487 kB |
| Scan as PNG | 2,266 kB | 2,830 kB |
| Scan as JPEG 85 | 328 kB | 440 kB |
| Text with layout as JSON | 13.3 kB | 41.8 kB |
| The same with Deflate | 4.2 kB | 11.1 kB |

No page image by the rule is above the 2 MB of L19.

## Second OCR of the amounts

RapidOCR reads the amounts of a page with a text layer again in **0.57 s per page** (median of 5 runs after a warm-up; slowest run 0.71 s, slowest page 1.81 s). The set had 1,025 amounts on 40 pages. All agreed with the text layer, and a planted difference was seen.

## What changes in the design

| Topic | Decision |
|---|---|
| Engine | RapidOCR with `use_cls` off |
| L28 | 95 for amounts, 80 for all other values. The 95 is preliminary, because the sample has few wrong amounts |
| Number with a letter or a strange sign | Always `UNCLEAR`, whatever its confidence is |
| Field without a value | Always shown to the person |
| Page image | 360 KB in the size table, not 300 KB |
| Page without text and marks | Found before OCR |
| L19, L30, L31, L38 | Stay |
| L46 (120 s per page) | Stays. On an empty machine the slowest page needs less than a tenth of it. A very busy host can still reach it |
| Second OCR of amounts | Its time is known. If we add it is not decided |

## Not measured

Each point is in [UNVERIFIED.md](../UNVERIFIED.md).

- A flat scanner at 300 and 400 dpi, and a plain photo.
- Real papers with other fonts, stamps or handwriting. One generator made all pages.
- 5 timed runs of the chosen setting with real scans on an empty machine, and a host with much other work.
- How a whole page that is turned is made upright, now that RapidOCR does not turn lines.
- Text layers of real programs with faults. The faults were planted.
- gVisor, the target host, and two units at the same time.
- EasyOCR: 5 timed runs, a run on the GitHub machine, and 216 dpi with more memory. It is not chosen, so this stays open.
