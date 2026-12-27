# Official samples: tax year 2025

Papers of Swiss tax offices for the quality set and spike 3 ([part 06, sections 18.1 and 19](../../docs/spec/06-ai-analyst.md#181-sets), [part 10, section 3](../../docs/spec/10-testing-and-quality.md#3-test-data)).

**No file of this list is in Git.** No office gives a clear permission. `ci/official-samples.sh load <folder>` loads the files and is red when a hash is different. It does not ask the server of a row with the mark "by hand".

## Files

"Key amounts" is the count of the section below. "In Git" is `yes` only with a clear permission. The script reads this table: a line that starts with a file name must have all six columns.

| File | Key amounts | Read on | In Git | SHA-256 | Address |
|---|---|---|---|---|---|
| `zh-guide-2025.pdf` | 12 | 2026-12-23 | no | `cb2cf2e63520d9f3afe91e33e131222b35499b53b740f842817b35039eb7c812` | <https://www.zh.ch/content/dam/zhweb/bilder-dokumente/themen/steuern-finanzen/steuern/natuerlichepersonen/2025/est-wegleitungen/305_Wegleitung_ZH_2025_HA%20bf%20DEF.pdf> |
| `zh-da1-sample-2025.pdf` | 0 | 2026-12-23 | no | `c76b979b7457d944b17a9f8479aa8b6ea963292e27de1120769e7dcd44f1f250` | <https://www.zh.ch/content/dam/zhweb/bilder-dokumente/themen/steuern-finanzen/steuern/natuerlichepersonen/2025/vst-formulare/Muster%20DA-1%20ZH%202025.pdf> |
| `lu-guide-2025.pdf` | 11 | 2026-12-24 | no | `a4a776a2941ff22c3292e3dc44ca52d738af055ef9a8e2a7d29687f583d3adb3` | <https://steuern.lu.ch/-/media/Steuern/Dokumente/Steuerformulare/2025/Wegleitung930109LU2025HADEFneu.pdf?rev=b51fd00119164c708400ac59aa7f133e> |
| `zg-guide-2025.pdf` | 6 | 2026-12-24 | no | `2782e8679fce5f64366cddc456135cbe692d9572c5c626f90ba56027120959af` | <https://cdn.zg.ch/dam/jcr:17c572af-908f-43a5-96b0-0fd25983f924/Wegleitung_2025_StKtZug_A4_20251119.pdf> |
| `gr-guide-2025.pdf` | 6 | 2026-12-24 | no | `974724fff71b89a6923ec9d49602ad33e6cef2b57b0ad11d1821cce5d5f36652` | <https://www.gr.ch/DE/institutionen/verwaltung/dfg/stv/steuererklaerung/einkommens_und_vermoegenssteuer/WegleitungenMerkbltter/Wegleitung%202025%20Prim%C3%A4rsteuerpflichtige.pdf> |
| `be-school-case-2025.pdf` | 6 | 2026-12-23 | no | `204f7b4d5ba15b2cd8fa99d2e41d4b6beb196187ec55b2cc6850ef84a039854f` | <https://www.sv.fin.be.ch/content/dam/sv_fin/dokumente/de/loesung-formulare_de.pdf>, by hand 2026-12-26 |
| `estv-guide-2a-2025.pdf` | 0 | 2026-12-23 | no | `aff1db2d971a1ba74aba7b17730f4653e2a917ec7c40fc29fdee17a482683964` | <https://www.estv.admin.ch/dam/de/sd-web/5fxi0vnMoACl/dbst-wgl-02a-2025-de.pdf> |
| `estv-leaflet-form-21-2025.pdf` | 0 | 2026-12-23 | no | `df3961460e44fb8ac8093cbe67d487252907f35387521c3c3047e80991082720` | <https://www.estv.admin.ch/dam/de/sd-web/bwQT3vUiDRc1/dbst-mb-21edp-2025-de.pdf> |
| `ch-dbg-2025.pdf` | 0 | 2026-12-24 | no | `d8004e1a4baadb44cba60bffa4c7ff28c3bb9ab59aa0814dd32ad3eb3dabb6cc` | <https://www.fedlex.admin.ch/filestore/fedlex.data.admin.ch/eli/cc/1991/1184_1184_1184/20250101/de/pdf-a/fedlex-data-admin-ch-eli-cc-1991-1184_1184_1184-20250101-de-pdf-a-9.pdf> |

- **By hand:** the server of Bern has given no answer to the machines of GitHub since 24 December 2026. We do not work around this. A person or an agent loads the file on a normal computer with `ci/official-samples.sh by-hand <folder> be-school-case-2025.pdf`, and writes the date that it prints into the row. The date is good for 90 days.
- The address of the Bern file has no year. The office will put the next year there, and then the loader is red.
- The federal papers have no filled amounts. They are sources for the question sets in [testdata/quality](../quality/README.md).

## Key amounts: 41, fewer than 50

**Decided by the owner on 24.12.2026: only these official amounts, never real private papers** (artyomsv/scrivener#71; part 06, section 18.1). The stop sign of spike 3, step S3, is answered. For the proof of 98%, 149 key amounts are needed (part 06, section 18.3).

Counted are only filled amounts of fields that part 07, section 6, marks as key amount, once per paper. This is one first count by eye; the two people of artyomsv/scrivener#72 check the count.

| Paper | Pages of the PDF | Salary certificates | Tax return | Total |
|---|---|---|---|---|
| Zurich guide | 33 to 38 | 2 with 3 amounts each | 6 | 12 |
| Lucerne guide | 13 to 19 | 2 with 3 amounts each | 5, one column for state and federal tax | 11 |
| Zug guide | 14 to 19 | none | 6 | 6 |
| Graubünden guide | 13, 21, 31 | none | 6 | 6 |
| Bern school case, solution | 9, 11 | none | 6 | 6 |
| Zurich sample DA-1 | 1 | none | none | 0 |
| **Total** | | **12** | **29** | **41** |

- Salary certificate: gross salary, ordinary pension fund contribution, net salary. Tax return: total income, deductions, net income, taxable income for state and federal tax, taxable assets.
- The samples hold many more amounts, for example in the lists of securities. Their paper types have no key amounts in part 07, so they do not count.
- Only 12 amounts are on a paper that a user gets from an employer. No official sample of a bank statement, a pillar 3a certificate or an insurance statement was found for 2025.
- 29 amounts are on tax returns, and 23 of these are on forms of other cantons than Zurich. The papers come from five offices, and amounts of one paper are not independent.
- Some papers are drawn at an angle, or an arrow covers part of them. One gross salary of the Zurich guide is partly covered but readable.
- Also read, without a filled sample that counts: guides of St. Gallen and Solothurn for 2025, and the instructions for the salary certificate 2026.

## What the sites say about reuse

This is what a normal reader understands, not a lawyer, and no legal advice. The question to the lawyer stays open (NFR-37). All statements were read on 23 and 24 December 2026. A public repository gives copies to everybody, and that is more than own use.

| Office | What the site says (German, short quote) | Statement | Clear permission for Git |
|---|---|---|---|
| Canton Zurich | "dürfen deshalb nur angesehen, zum Eigengebrauch heruntergeladen und ausgedruckt werden". Other use only with consent. Version 4.0 of 18.01.2024 | [Nutzungshinweise](https://www.zh.ch/de/nutzungshinweise.html) | no |
| Canton Lucerne | Download and print are permitted. "Ohne unsere vorherige schriftliche Zustimmung sind Reproduktionen, Modifikationen und das Weiterverwenden" for public or commercial purposes forbidden | [Disclaimer](https://steuern.lu.ch/disclaimer) | no |
| Canton Zug | No statement found on the two pages that the site links | [Impressum](https://zg.ch/de/impressum), [Nutzungsregelung](https://zg.ch/de/nutzungsregelung-datenschutz) | no |
| Canton Graubünden | Download and print are permitted. Reproduction for public or commercial purposes only with written consent | [Impressum](https://www.gr.ch/de/Seiten/Impressum.aspx) | no |
| Canton Bern | "Für die Reproduktion von sämtlichen Dateien, ist die schriftliche Zustimmung des Urheberrechtsträgers im Voraus einzuholen." | [Rechtliches](https://www.sv.fin.be.ch/de/tools/rechtliches.html) | no |
| Federal tax administration | "Für die Reproduktion jeglicher Elemente ist die schriftliche Zustimmung der Urheberrechtsträger im Voraus einzuholen." | [Rechtliches of the federal authorities](https://www.admin.ch/gov/de/start/rechtliches.html) | no |

If an office gives a written permission, name it here with its date, and only then set "In Git" to `yes`.
