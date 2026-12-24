# Test data

The rules are in [part 10, section 3](../docs/spec/10-testing-and-quality.md#3-test-data). This repository is public, so each file here can be read by everybody.

| Folder | Content |
|---|---|
| [`made/`](made) | Files that [`tools/test-files`](../tools/test-files) writes. Nobody changes them by hand |
| [`formats/`](formats/README.md) | One locked record per format version, with its `TEST-` key |
| [`official/`](official/SOURCES.md) | The list of official samples with address, date, permission and hash |

## Made files

| File | Content |
|---|---|
| `TEST-letter.pdf` | One letter with 2 pages and a text layer |
| `TEST-letter-scan.pdf` | The same letter as pictures without a text layer, a little crooked, with noise |
| `TEST-table-photo.jpg` | One page on a grey table, seen from the side |
| `TEST-several-papers.pdf` | 3 papers in one file with a text layer: letter (pages 1 and 2), table (page 3), form (page 4) |

- The name starts with `TEST-`. Each page shows `TEST PAPER, NOT A REAL DOCUMENT`.
- Permitted numbers: `CHF 0.00`, `CHF 0.01`, `1970-01-01`, `01.01.1970`, `TEST-0000`, the address `TEST-Strasse 0, 0000 TEST-Ort` and page numbers. The list is in `tools/test-files/check.py`.
- No logo, name or number of a real company, bank, office or person. No sentence from a real paper.
- The same script writes the same bytes: no clock, fixed seed, fixed packages. The pages use the font Bitstream Vera, which comes with reportlab.

**To change a file:** change the script and push. The job `made-files` is then red and offers the new files. Take them with `gh run download <run> -n made-files`, look at each page and commit them.

## Never in Git

- **Hostile files**, for example a damaged PDF, a very large picture or the EICAR text. A test makes them when it runs and deletes them.
- **`CANARY-` markers.** Each run makes new ones.
- **Real papers**, also not with black bars.
- **Official samples without a clear permission.** `ci/official-samples.sh` loads them.
