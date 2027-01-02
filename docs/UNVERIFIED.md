# Not verified yet

Claims that nobody has proven, and the proof when it exists. A claim leaves this page when a test in CI covers it.

## Tools in this SHA-256 repository

Rules: [part 11, section 13](spec/11-ci-cd-and-release.md#13-sha-256-rules-d18).

| Tool | Event | Result | Proof |
|---|---|---|---|
| `actions/checkout` v7.0.1 | push | works, 23.12.2026: format `sha256`, 64 characters, event and folder are equal | [run](https://github.com/artyomsv/scrivener/actions/runs/51421593121) |
| `actions/checkout` v7.0.1 | pull request | works, 23.12.2026: format `sha256`, the merge commit has the right two parents | [run](https://github.com/artyomsv/scrivener/actions/runs/51421729599) |
| gitleaks 8.30.1, full history | pull request | works, 23.12.2026: a planted value that a later commit removed is found, with its 64-character commit. The number of scanned commits equals the number of commits with a scannable change. Merges and commits that only delete are not in this number | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196059) |
| Semgrep 1.190.0, `--baseline-commit` | pull request | works, 23.12.2026: only the new finding is reported, the old one is not | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196498) |
| osv-scanner 2.8.1 | pull request | works, 23.12.2026: exit code 1 for a planted old library, 0 without it | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196458) |
| Trivy 0.77.0 on a folder | pull request | works, 23.12.2026: exit code 1 for the same library, 0 without it | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196458) |
| Spotless 8.12.0, Gradle 9.9.4, Java 25 | pull request | works with `lineEndings = UNIX` and without `ratchetFrom`, 23.12.2026: a bad file fails. `ratchetFrom` stops with an error of JGit. The good case failed once in 11 runs during a download of Gradle | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196429), [failed run](https://github.com/artyomsv/scrivener/actions/runs/51438696642/job/158950118417), [8 repeats](https://github.com/artyomsv/scrivener/actions/runs/51439317062) |
| `docker buildx bake` from the folder, no push | pull request | works, 23.12.2026: the 64-character commit is in the tag and the label; a missing file fails | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196459) |
| `github/codeql-action` v4.39.7 from a workflow | pull request | works, 23.12.2026: GitHub accepted the upload for a 64-character commit; a planted fault is found (not uploaded). On a pull request it reports only changed lines | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196510), [planted fault](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196590) |
| Dependabot updater, command line tool 1.99.0 | pull request | second way works, 23.12.2026: `--commit` refuses 64 characters, `--branch` finds an old npm library and an old action and names the right base commit | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196548), [action](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196802), [refused](https://github.com/artyomsv/scrivener/actions/runs/51438300240/job/158948752792) |
| Dependabot on GitHub | schedule | works for Gradle, 24.12.2026: three pull requests for the folder `/`, one open at a time; `ci gate` and `security gate` started on each. The run for actions read `/`, `/.github/actions/setup-java` and `/.github/actions/setup-node`. The runs for pip and Docker ended well. Alerts and security updates are on (read on 25.12.2026). **Open:** npm, whose run stopped at the time limit; no pull request for another ecosystem came yet | artyomsv/scrivener#762, artyomsv/scrivener#771, artyomsv/scrivener#784, [actions](https://github.com/artyomsv/scrivener/actions/runs/51644915327), [pip](https://github.com/artyomsv/scrivener/actions/runs/51644915646), [Docker](https://github.com/artyomsv/scrivener/actions/runs/51644915816), [npm](https://github.com/artyomsv/scrivener/actions/runs/51644916537) |
| Draft release through the API | by hand | works, 23.12.2026: GitHub kept a draft with a 64-character `target_commitish`; it was deleted, and no tag was made. Publishing it is not tested | - |
| `codeql.yml` | push, once on its branch | works, 24.12.2026: a result for Java and for JavaScript with a 64-character commit; the second run of the same commit gives no work. Open: GitHub starts the schedule only from `master`. After the merge, look at the first night (E05-11) | [run](https://github.com/artyomsv/scrivener/actions/runs/51478770094), [same commit again](https://github.com/artyomsv/scrivener/actions/runs/51476296430) |

**Answer: works.** The repository stays with SHA-256. One point is open: the npm part of Dependabot on GitHub (E05-12).

## Claims of the specification

One table per part, from its section "Not verified". Parts 06, 07 and 08 have no such section; their rows come from the open points and the text. "Slice" and "spike" are the names that the part uses. A slice belongs to the last section of its part, if no other part is named.

- When a claim is proven, add the proof as a link to a test or a run. When a test in CI covers it, delete the row here and in the part.
- A new claim without a proof gets a row here in the same pull request.
- All numbers with (T) in all parts are targets. Nobody measured them.
- Open decisions are not here. They are in [decisions.md](decisions.md) and in section 15 of part 11.
- The points of [README, section 19](spec/README.md#19-changes-and-open-decisions) are in parts 01, 03, 04 and 08.
- No real document is stored yet, so migrations may still be rewritten (part 09, section 22). The day when this ends is written here and in AGENTS.md.

### Part 01: Keys and sessions

Source: [section 23](spec/01-keys-and-sessions.md#23-not-verified-and-open).

| Point | Closed by |
|---|---|
| Vault code form of 8.1 with other password apps, in Firefox and on Android; with the code field of the app, which has no `name` (the field of the first test had one); the same code on a second device; the user name text; what each app does when a new code is saved for the same user name (section 15). No result yet: tests by hand are open ([record](spikes/spike-1-vault-code.md)) | Spike 1, with D15, before K10 |
| Derivation of 8.5 on the real devices. Chromium, Firefox and WebKit on Linux make the same keys as Java, 23.12.2026 ([record](spikes/spike-1-vault-code.md)). Open: Safari on a phone | Spike 1, before K12 |
| Quarkus 3.40: `sid` in the back-channel event | Slice K15 |
| End of the login after a fresh login (10.3): Keycloak can count its longest time from the first login and not from the new `auth_time`. Then the login ends before `loginEndsAt`. The vault never stays open for longer | A fresh login near the end of a real one, E14-11 |
| Fresh login (12.2): another person logs in on the page of Keycloak that asks for the password again. The rule of 10.4 must then end the vault session | The account deletion, E14-11 |
| Which settings of a realm change the meaning of the level 1 (12.2): other names for the levels, a passkey, another login service, a policy, a mapper. They come from the sources of Keycloak 26.8.4. T-ARC-19 refuses them in the file, but only the other names were tried with a server | Before one of them is wanted |

### Part 02: Data model

Source: [section 18](spec/02-data-model.md#18-not-verified).

| Point | Closed by |
|---|---|
| All SQL of this file on PostgreSQL 18 | Slices DM1 to DM19 |
| `--no-unlogged-table-data` together with `pg_read_all_data` and row-level security | Restore test, part 09 |
| Size assumptions of section 17. Page images and text are measured with 40 scanned pages ([record](spikes/spike-2-ocr.md)), and the index: 142.3 MiB of locked files for 25,000 pages, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)) | Spike 2 |
| The deletion of objects without a row, by their age, in a real S3 (section 12.3). S3 sets the time of an object itself, so no test can have one that is older than 7 days. The tests use a list and a storage in memory. The list, the time of an object and the deletion with all versions each run alone against a real S3 | artyomsv/scrivener#331, before anybody turns on the flag `delete-object-garbage`. This is one of the conditions, see [R05, section 2](runbooks/R05-deletion-late.md) |
| A deletion goes on after the process is killed in the middle of a step (section 14.1). The tests throw an error at six places and start again, on a real PostgreSQL with a storage in memory (`DeletionStopTest`). Open: a real process that is killed | A test of the running stack |

### Part 03: API

Source: [section 19](spec/03-api.md#19-not-verified).

| Point | Closed by |
|---|---|
| Quarkus gives a raw body as a stream and writes nothing to disk. Works in the trial with 50 MB, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)) | Test in slice AP9 |
| All limits with (T) in section 1, 7.3 and 15 | Load test, part 10 |

### Part 04: Jobs and sandbox

Source: [section 29](spec/04-jobs-and-sandbox.md#29-not-verified).

| Point | Closed by |
|---|---|
| Memory of the internal listener with the real handlers, S3 and more than one stream. With a test handler, one stream of 200 MB raised the held memory by max 0.09 MB in 3 runs, 25.12.2026: heap after a clean-up and network buffers, looked at ten times during the stream ([job](https://github.com/artyomsv/scrivener/actions/runs/51737861206/job/159941693463), red on purpose to show the numbers). The limit of 32 MiB is a test in CI | Slice 9 |
| The part of T-ISO-09 for good tokens: a user token on `/internal`, a runner token on `/api`, a job token with the inputs of another job. Today the internal port refuses each token | Slices 4 and 9 |
| Standard input with docker-java on Docker Desktop | Slice 6 |
| `keytool` as a child process in the runner image | Slice 6 |
| docling, RapidOCR and ClamAV with read-only root, `noexec` and no temporary files on disk. Works on Docker with 5 clean pages, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)). A search for a marker found nothing on the host after a normal run, a killed run and, with core limit 1, a crashed worker ([run](https://github.com/artyomsv/scrivener/actions/runs/51500228295)). Open: 40 pages, hostile files, Kubernetes, gVisor, Docker Desktop | Spike 2 |
| Core dump limit 1: no page content on the host disk after a crash. Works on Docker, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51500228295)). Open: a pod, where the first process sets the limit; how a Java program in an image without a shell sets it; the crash of a Java process | E02-13; slices 6 and 18 |
| `clamscan` with the command of section 20.4 on the target host and with gVisor; with 40 pages and real hostile files; ClamAV 1.4.7, which repairs faults that let a hostile file stop the scan of 1.4.6. Debian does not have it yet for our release, and brings new versions as normal updates. Its `libxml2` also has open faults. artyomsv/scrivener#1158 has the list: no `SCAN` job for real papers before that. With 1.4.6 and the official signatures it works on GitHub machines, 24.12.2026: max 23.4 s for 50 MB ([run](https://github.com/artyomsv/scrivener/actions/runs/51495349840)) | artyomsv/scrivener#1158; E02-13; slice 10 |
| What `clamscan` does not see: some pictures and contents of a PDF, a locked PDF inside of another file, some packed files (section 20.4 has the list). And locked PDF files are all refused | artyomsv/scrivener#1183; the rest: artyomsv/scrivener#1158 |
| T-UPL-05: the state `BLOCKED`, where only delete is possible. `docproc` gives `virus_found`, also for the EICAR text in a PDF, but nothing starts a `SCAN` job yet | artyomsv/scrivener#378 |
| The test port of the runner on the first address of each unit network, when the runner is a container (section 17.3) | Slice 7 |
| Tink for Python in the product: HPKE and streaming with the same bytes as Java. Works in the trial with Tink 1.16.1 for Python and 1.24.0 for Java, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)). Open: the product code, the real packet, other processors than x86-64 | Test T4 of part 01, slice 9 |
| Memory of the gateway with an 8 MiB request in its real container of 192 MiB (L39). The installed program without a container stays under it (T-GTW-02) | The first gateway image |
| No early refusal of the gateway is lost (04, section 19.7). Measured only on one machine, over localhost, with 40 MB, and with a client that sends on after the answer (T-GTW-09). The gateway closes at once and does not wait as `vault-service` does. Open: client and gateway in two separate containers, k3s and gVisor | The first gateway image, and T-SBX-10 |
| Memory of the agent with 50 documents | Slice 17 |
| `usage` numbers, answer format and tool calls of the Swiss provider | Spike 3 |
| Admission policy on sub-paths of pods, and optional CEL fields on the chosen cluster | Slice 20 |
| Name lookups in an `internal` Docker network fail. They failed in all 100 rounds of the trial with Docker 28.0.4, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51468600946)). Open: the probe in Java | Slice 7 |
| The probe sees a wall that opens late or not at all. Works on Docker in 20 of 20 starts per case, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51468600946)). Open: k3s and gVisor | Spike 2, E02-13 |
| The memory of `main` is closed for its workers, and no process of a worker stays (04, section 20.2). Tested as a program on Linux. Open: the real container, k3s and gVisor | The first runs of the image with gVisor, and T-SBX-10 |
| gVisor with memory volumes: speed and memory accounting, also for RapidOCR with 40 pages. Without gVisor: [record](spikes/spike-2-ocr.md) | Spike 2 |
| Signature claim that many nodes can read on the chosen cluster | Part 09 |
| Field names of the pod name and pod UID in the answer of the Kubernetes token check (section 9) | Slice 20 |

### Part 05: Documents and search

Source: [section 22](spec/05-documents-and-search.md#22-not-verified).

| Point | Closed by |
|---|---|
| RapidOCR on other scans. Measured with 40 made pages, scanned with a phone at about 220 to 245 dpi ([record](spikes/spike-2-ocr.md)). Open: a flat scanner at 300 and 400 dpi, a plain photo, real papers with other fonts, stamps or handwriting | The owner scans the pages again; official samples |
| `README.txt` and the words of `access-log.csv` and `vault.csv` in an export (section 18.2). No native speaker has read the German text. Its command for Windows ran in PowerShell 5.1 of Windows 10 by hand and runs in PowerShell 7 in a test on Linux; the one for macOS runs on Linux. Open: a Mac, and the steps for Excel and LibreOffice with a real program | Before the first invited person |
| The memory for the tables of an export (section 18.2): about 2 MB for a full vault with usual names, and about 45 MB at most, is calculated | T-PER-05 |
| A browser shows a part that is cut as a failed download (section 18.1). Chromium, Firefox and WebKit of Playwright did on the real stack ([run](https://github.com/artyomsv/scrivener/actions/runs/53277286540)), when the test was still in `exportService.spec.ts` and the parts were small. Now it is in `exportCut.spec.ts` with parts of the normal size, and this has run only in Chromium. Open: the next full run for the other two, the real Safari and a real person | Before the first invited person |
| What the real Safari does when a part answers with an error after the page has asked first (08, section 3.6). Tried once with Playwright ([run](https://github.com/artyomsv/scrivener/actions/runs/53289876085)): in all three the page stays; Chromium and WebKit show a failed download, and Firefox opens a second, empty tab | Before the first invited person |
| The German texts of the page for the export (08, P26). No native speaker has read them | Before the first invited person |
| L46 (120 s per page) on a host with much other work. On an empty GitHub machine RapidOCR needs 7.21 s per page and max 11.11 s for one page, with made pictures ([run](https://github.com/artyomsv/scrivener/actions/runs/51848870998)). On a busy local machine one page took 153.5 s ([record](spikes/spike-2-ocr.md)). Likely cause: the load | Slice 9; T-PER-03 on the target host |
| Two `OCR` units at the same time, and the target host | T-PER-03 |
| A whole page that is turned. RapidOCR runs without its step for turned lines, so another step must make the page upright first (section 6.2) | Slice 9, with a `TEST-` page turned by 90, 180 and 270 degrees |
| Memory and opening time of a full index on the target host; L63 with S3, the queries of the catch-up and the check of the vault code. On GitHub machines, 24.12.2026: with blocks of max 256 KiB an index at rest has max 181.1 MiB, so L60 fits; with default blocks it has 314.5 MiB after changes. Opening from the disk took max 2.60 s for the measured part ([run](https://github.com/artyomsv/scrivener/actions/runs/51482848129)) | Slices 13 and 14; T-PER-01 and T-PER-05 |
| L66 (320 MiB) for a rebuild and for merges. Measured on GitHub machines, 24.12.2026: rebuild 320 MiB ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)), largest sample during merges 303.5 MiB ([run](https://github.com/artyomsv/scrivener/actions/runs/51482848129)). Open: the target host; many changes in one go, where the whole process needed 640 MiB; what happens when a merge, or a rebuild that is found only after the opening, has no room in the sum of all indexes | Slice 14 |
| Document list with 5,000 entries in less than 50 ms (section 13). Not reached: median 71 ms ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)) and 138.5 ms on another machine ([run](https://github.com/artyomsv/scrivener/actions/runs/51482848129)), code not tuned. L62 passes | Slice 15 |
| Not every lost part of a page is found, and PDFium says nothing. The whole list is in [05, section 6.3](spec/05-documents-and-search.md#63-page-images), "can be white or wrong". **The most important ones:** a scan whose bytes are wrong but still readable can be partly white. A broken small picture inside of the text can take signs with it, so `1234` becomes `234`. A letter that the font does not have is missing or looks different. A field can show an old value, and a button can lose its logo. A layer that is switched off is not shown. With a broken colour profile the colours can be wrong. **Open:** how often this happens in real papers, and how many pages of real scanners and office programs have a shape that our tables do not know. Such a page is refused, not shown wrong. Only a small broken picture (L87) gets a grey box, and then its page is `unsure` | artyomsv/scrivener#1478, before the first real papers (G4) |
| **No value of an unsure page counts as sure (05, sections 6.4, 8.3 and 9.4).** The mark `unsure` comes into the page set, and the schema needs it. But no code reads values or page sets yet, so nothing tests the last step: a value of such a page is `UNCLEAR`. Also open: the text about the grey box on page P06, which does not exist yet | artyomsv/scrivener#399, artyomsv/scrivener#403, artyomsv/scrivener#405, artyomsv/scrivener#458, artyomsv/scrivener#459 |
| The limit of 5% for broken pictures (L87) is a decision, not a measurement. Nobody knows how large broken logos in real papers are. Also open: how many real papers with a broken logo mix colours in another way than `Multiply`, and how many split files have a broken picture on a coloured ground in a field that no form names. They are all refused | artyomsv/scrivener#1478 |
| A deletion that moves the marks of the copies holds the row of the vault for less than about 1 second with 5,000 documents (section 11.3). It opens every document of the vault under this row. Measured only in a trial that was not merged: 141 to 214 ms beside 4,900 documents on one GitHub machine (artyomsv/scrivener#1352). No test on `master` guards the limit, and many deletions one after another add up | A measuring test in the full run, before a page deletes many documents in one go. Over the limit: collect the marks before the lock and open again only what changed |
| Pillow without CVE-2026-137940 (medium, in `ImageMath`). Our code does not use `ImageMath`. The repair is in the code of Pillow but in no release: 13.0.0 is the newest, 27.12.2026 | Take the next release of Pillow |
| XML with outer entities in a bank statement. T-SBX-07 tests only XML inside of a PDF | `STATEMENT_IMPORT` |
| L12 with scans: a clean grey page with 300 dpi has about 556 KB ([run](https://github.com/artyomsv/scrivener/actions/runs/51467829995)), so such a scan reaches the 50 MB of L11 at about 90 pages and never the 200 pages of L12 | Decision about L11 and L12; real scans |
| S3 PUT of a stream with a known length, without a repeat, on the final host. Works on SeaweedFS 4.58 with 50 MB and a heap of 64 MB, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51674540667)) | The tests of slice 1 against the final host |
| L83 on the final host. Tested with SeaweedFS that hangs or is killed, 31.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/53016154735)), and with a made server (`SilentStorageTest`, 8 tests, [job](https://github.com/artyomsv/scrivener/actions/runs/53027098405/job/164194419209)) | The tests of slice 1 against the final host |
| The limit of 95 for amounts (L28). Preliminary: spike 2 had only six wrong amounts with the first setting and two with the chosen one | More scans, T-QUA-01 |
| Text layers of real programs with faults. Spike 2 used planted faults, 12 pages of official forms and made pages (section 6.1) | Official samples |
| A second OCR of the amounts against a PDF that shows one number and holds another (section 6.1). The time is known: 0.57 s per page. Open: the decision, and a test with such a PDF | Owner; slice 9 |
| The request directly after a refused file reaches the service. nginx says `keep-alive` in the early answer and then closes the connection. Chromium, Firefox and WebKit on Linux lost and doubled 0 of 450 requests each, 27.12.2026 ([job](https://github.com/artyomsv/scrivener/actions/runs/52036520312/job/160895140712)). But Chromium sent only 2 of them on the connection of the refused file, and for the other two browsers this was not recorded. Open: this case in each browser, Safari on an iPhone, and a slow network between browser and `web` | artyomsv/scrivener#1143 |
| Phone browsers and HEIC | Test with real phones |
| Number of value set versions in real use | Count on the owner system |

### Part 06: AI analyst

Source: [section 21](spec/06-ai-analyst.md#21-open-points).

| Point | Closed by |
|---|---|
| Schema enforcement, tool choice, token numbers, rate limits, prices and page images at the Swiss endpoint | Spike 3, S1, S2 and S8 |
| LangChain4j with an HTTP client that trusts only the certificate of the unit | Slice 3 |
| Output cap for models that think. Swiss models: 4,096 (L53) | Spike 3 |
| Characters per token in German for each model: 3.0 (T) | Spike 3 |
| Text order of tables in official PDFs | The editor compares pages with tables |
| A corpus release with all official sources stays below 30 MB packed and 150 MB unpacked (section 16.5, T) | The first real release: write down both sizes here |
| Enough official samples with filled amounts exist (section 18). Search of 24.12.2026 for tax year 2025: no, 41 key amounts by a first count, 50 were asked for ([list](../testdata/official/SOURCES.md)). Decision of the owner of 24.12.2026: only these official amounts, no real papers. So 98% stays without a proof | Two people check the count, E03-07 |
| The questions, sources, pages and readings of [E3 and E4](../testdata/quality/README.md) are right, and E5 is fair. A script found the words on the named pages on 24.12.2026, not in CI | A second person sets each case to `CONFIRMED`, E03-08 |
| Copies of official guides, liability for hints, consent texts | Lawyer |

### Part 07: Tax pack Zurich

Source: [section 23](spec/07-tax-pack-zurich.md#23-open-points).

| Point | Closed by |
|---|---|
| Full-year guide and forms for 2026 | Forms page of the canton in January 2027 |
| Constants of the rule set 2026 (07, section 12). They were compared only with the specification, not with the official guide for 2026, which is not in the repository. All of them stay `PRELIMINARY` | A person compares each one with the official guide and forms, before it is `CONFIRMED` |
| Two checked names of one bank or insurer that are not alike count as two issuers (07, section 11) | Owner |
| Year of a medical bill: bill date or payment date | Tax office. ZStB 32.1 and federal circular 11 do not say it (read on 26.12.2026) |
| Rounding of the lines of the forms 300, 355, 360, 365, 367 and 370. Form 340 says it (part 07, 10.5) | Demo of ZHprivateTax; else tax office |
| Line 490 with more debts than assets: 0 or an amount below 0 | Demo of ZHprivateTax; else tax office |
| German names of papers and fields with `-` in "Named in" (07, sections 5 and 6): no official paper names them. Also open: how banks, insurers and day nurseries really name them | Samples of real papers that the owner sees; reading instructions |
| The instructions of the pack for split, reading and analyst (07, sections 7 and 19) give right answers. No AI provider has read them. Also open: headings of private papers (7.1), and that a form 11 of an unemployment fund is a `daily_allowance` | Spike 3; reading test with official samples; T-QUA-01 to T-QUA-06 |
| English names of papers and fields are our own translations (07, section 20): no office has confirmed them | The owner reads them on the pages; official papers in English where they exist |
| Amounts in the lists for childcare and health costs (section 14): as printed, and minus the refund | ZStB 34.1, no. 46, and ZStB 32.1; else tax office |
| Federal part of a flat childcare bill that is not deductible (07, section 12): no federal source was read, so the pack has no constant for it | A federal paper in the corpus; else tax office |
| Which lines of form 300 a paper without support opens, by its topic (07, section 10.2). Chosen by the names of the lines | Tax office or tax expert |
| Pairs of a guide line with eCH-0278 and eCH-0119 (07, section 17) were compared by name only. Also open: the element for the lines 284, 390, 404, 406, 412, 416, 460 and 540 | Text of both standards, before the export is built |
| Part-time and part-year rule for flat job costs | Text of the order behind ZStB 26.1 |
| Meals and shift work share one limit of the year, and no day counts twice (07, section 11, C09). Until then the pack asks | Tax office or tax expert |
| By how much part-time work or a part of a year reduces the flat job costs (07, section 11, C10). The federal order, [SR 642.118.1](https://www.fedlex.admin.ch/eli/cc/1993/1363_1363_1363/de), art. 7, paragraph 2, says "appropriately" and no number. The order of the canton for 2026, LS 631.33, does not have the rule. Until then the pack reduces nothing: it asks about part-time work, and the line needs a check with part-time work, without an answer and for a part of a year | Tax office or tax expert |
| Two-earner deduction (07, section 11, C24): a 3a purchase, daily allowances for the state tax, family allowances, and work together in one business. Until then the line needs a check if it would change | Tax office or tax expert |
| Names and order of the fields in ZHprivateTax 2026, accepted file types and sizes, accepted number format for "Copy" | Demo, when the 2026 version is online |
| Rules C01 to C35 are correct | Tax expert, if the owner decides so (D8). Until then the owner checks them |
| eCH-0196 versions 2.0 and 2.1 use the same namespace (section 13) | Official schema files, before the reader is built |
| A private person can import an eCH-0119 file (section 17) | Tax office |
| Liability for a wrong guide | Lawyer (NFR-37) |
| An answer in `child_upkeep` for a child who is not in the household any more makes the line `NEEDS_CHECK` (section 4.2). It is **not built**: today the answer changes nothing, and `ChildUpkeepTest` expects this. No route shows the guide yet | artyomsv/scrivener#596, before the first route that shows the guide |

### Part 08: User interface

Source: [section 24](spec/08-user-interface.md#24-open-points).

| Point | Closed by |
|---|---|
| React Aria and Trusted Types work with the strict CSP. For buttons, links, fields, lists, dialogs, the side panel, menus, tabs, tooltips and Lingui, `ci/component-page.sh` finds no report in Chromium behind the image `web`, also when the browser says that it is an iPhone. `ci/browser-set.sh` finds none on the start page in the real stack. Open: a list and a dialog in Safari on a real iPhone, also with its keyboard open | Slice 2 |
| All finished pages (`e2e/pages.ts`), form fields and their lists keep borders, focus and icons in the high contrast mode of the system (08, sections 16 and 19). They are drawn with borders for this. The tests prove that the focus ring is an outline and that no word is cut, but Chromium in CI did not replace the colours, so nobody has seen it | Slice 2, a person with this mode switched on |
| The Tab key reaches a radio group in which nothing is chosen. The shared check of the pages (10, section 14.2) does not ask for it | A test of the first page with such a group |
| The finished pages are accessible in Firefox and Safari, and with a real screen reader. The shared check runs in Chromium, and in the full run also in Firefox and WebKit. In a trial of the job of the full run, 31.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52862935104)), each page was green in Firefox and WebKit but one: the set-up while the camera is on. Its two faults are repaired (artyomsv/scrivener#1354), and its tests passed 10 of 10 times in Chromium, Firefox and WebKit, 31.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52883286156)). Open: the camera view with the keyboard in a Firefox and a Safari that a person uses. | A full run that is green in Firefox and WebKit; T-A11-07 by hand |
| Firefox does not delete the cookies of the app as those of a "bounce tracker", a site that only sends a person on to another one. Its warning came only in tests that open the address of the login directly. After a click on "Log in" there was none, in each login test in Firefox, 27.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52109540574)). By the [rules of Mozilla](https://developer.mozilla.org/en-US/docs/Web/Privacy/Guides/Bounce_tracking_mitigations) (read on that day) a press spares the site for 45 days. Open: nobody has waited to see that the cookies stay | Test by hand: Firefox in strict mode, log in with a click, wait two hours, open the app again |
| Filling of the vault code by other password apps, in Firefox and on Android. No result yet ([record](spikes/spike-1-vault-code.md)) | Spike 1. Pasting and typing always work |
| The set-up (P02) with the real service. `e2e/tests/setup/setupUnlock.spec.ts` does all 6 steps with a wrong code, two locks, and an unlock with each key and with a wrong code. A second test starts again with a new code, and replaces a saved recovery key after a fresh check; the old code and the old paper open nothing. No setting is changed for them. The secrets of these tests are random and new in each run, so the search of the stack does not look for its keys: the person in `stack-tests` is the proof for the containers. `setupContinue.spec.ts` stops after each step with the real service: one stop is a real logout, and the others are reloads. The other tests of the set-up have fake answers, also of all other faults. Open: a real password app saves the code and fills it in | The first use by the owner on the local stack |
| "Start again" in an old tab: the page reads the vault first and does not delete a tested code that it sees. Between this read and `restart: true` another tab can still pass the test. This is accepted: the person makes the code again, and no data is lost. Not seen with the real service yet | The browser test with the real service |
| Which call got the answer 499 on `/welcome` when `logout.spec.ts` ("after a logout, the next login in this tab …") was red once in the merge queue. The other tab polled there while the logout still ran, and it does not any more. But this test was green 80 of 80 times on the old page, and a poll that the test let through after the logout was not refused | The report of a red browser test now names the path of the refused call |
| QR code: uqr 0.1.3 draws it and passes the CSP ([record](spikes/spike-1-vault-code.md)). qr 0.7.2 reads it, in CI only from a drawn picture. Open: a real camera of a phone and of a Windows computer, real paper, glare, dim light, and Safari on an iPhone | The owner tests it with paper on a phone and on a Windows computer with a camera |
| The privacy page (P31) names no contact of the operator and no countries, because nobody has given them. A lawyer has not read its text, so it is marked as a draft | The operator and a lawyer, before the first invited household (E31-24) |
| A real device that sleeps over the end time while the tab stays visible: the page is empty about 1 second after it wakes (08, sections 3.7 and 4). `watchServer.test.ts` tests it only with a clock that the test moves | Test by hand on a phone and a laptop |
| A page that a real browser keeps for "Back" is empty, and it loads again (08, section 4). `pageLockEvents.test.ts` tests it only with events that the test makes | Test by hand in Chromium, Firefox and Safari |
| The total time limit of a session fits the exception of WCAG 2.2.1 (section 19) | Accessibility expert |
| Typing the recovery key with the keyboard of a real Android phone: while the keyboard builds a word, the app does not change the field, and after 4 characters the next field gets the focus. Only a unit test with made events exists | Test with a real phone |
| "Take a photo" on the upload panel (P05) gives a JPEG on a real iPhone. The text for a HEIC photo sends the person to this button. If it gives HEIC, the text is wrong | Test by hand on an iPhone, by the owner |
| The upload panel (P05) in Safari on an iPhone: after a file of a wrong type, the next file is sent at once and arrives (artyomsv/scrivener#1143). The browser tests of the panel run in Chromium, and their answers are made | Test by hand on an iPhone, by the owner |
| A drop of files on the drop area of the upload panel (P05) in a real browser takes the files, and a drop of only a folder says that nothing was taken. Only a unit test with a made drop event exists; the browser tests use the button "Choose files" | Browser test with a drop, or a test by hand |
| A deletion and a cancel from P27 in a browser with the real service. A finished program does not start with the flag `account-deletion`. `AccountPageWayTest` does both over HTTP, the page tests and the browser tests use made answers, and the real service only leads back to the page after a new login | The pull request that turns the flag on, after artyomsv/scrivener#324 |
| P27 when the login service is really away during the new login: the old login stays, and the person comes back to the page. Only page tests exist | Browser test with a stopped login service, or a test by hand |
| A lost answer of a deletion with a key, and then the real end of the login: P01 says that the account is possibly deleted. Only page tests with made answers exist | The same pull request as for the first row |
| A native speaker has not read the German texts of P27 and of the message above | A person who speaks German, before the flag is on |
| "Download original" on P05 saves the file in Safari on an iPhone and in an installed app. The page reads the file into its memory and presses a link with a `blob:` address, and it takes the address back after 10 seconds. The browser test runs in Chromium; the full run tries Firefox and WebKit on a desktop. An original of 50 MB on a phone with little memory is not tried at all | Test by hand on an iPhone with a small and a large file, by the owner |
| The memory of the browser holds nothing of an original after its `blob:` address is given back. JavaScript cannot erase memory for sure (part 08, section 4) | Not provable in a test. The claim is only that the address is given back |
| A lock while the browser still gives dropped files takes no file (P05). The unit test makes this wait with a made file. No browser gives a test a way to lock exactly then | Unit test only |
| Another person who logs in **without** unlocking, in a tab that this tab hears nothing of: the open tab drops the list only with the next answer of `/api/me`, of a poll or of a call that the service refuses. Until then the list of the person before is on the screen. The two guards of this page are tested: the message `opened`, and another `loginMark` | Browser test with two real logins in one browser profile |
| After `version_conflict` the rename form of P05 finds a document that moved to another page of the list. The page reads the pages one after the other. A document that moves a second time during this read can be missed, and then the form says `not_found` for a document that exists; a new press on "Save" reads again. A page that keeps a row or a form in its own state other than the list of P05 does not drop it after another login. P23 (`/settings/keys`) shows names of the open vault too: by the code it is safe, because its part unmounts while its data is reset, but no test runs another login on P23 | Unit tests and one browser test with answers of the test, for one move. No test moves a document during the read. A browser test with another login on P23 |
| `D-DELETE` on P05: the second question for a frozen return, the line about the AI provider and the deletion of several documents are not built, so nothing tests them. The dialog was not tried in Firefox, WebKit or Safari on an iPhone. The part of step 2d of T-UIX-01 has no "view", because P06 is not built. The time of 700 ms before the button takes a press was chosen and not tried with people | "View" in `mainPath.spec.ts` with P06; the cases with E29 and E20; a test with a real phone; the full run in the other browsers |
| Safari on an iPhone asks before a reload or a closed tab with unsaved input (part 08, section 16, rule 7). Perhaps it shows no question there, and the typed text is lost. A test in Chromium sees the question at a reload | Test with a real iPhone |

### Part 09: Build, deploy, operate

Source: [section 26](spec/09-build-deploy-operate.md#26-not-verified-and-open).

| Point | Closed by |
|---|---|
| GitHub Actions, Dependabot, CodeQL and scanners with a SHA-256 repository | Slice B01 |
| `jlink` base image for Java 25 | Slice B06 |
| Browser with a local CA. Chromium in CI trusts it (`ci/test-browser-frame.sh`). Open: a password app on such a page ([record](spikes/spike-1-vault-code.md)) | Spike 1, slice B08 |
| SeaweedFS 4.58, checked by `ci/test-local-stack.sh`, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51523895153)). **TLS:** works with `-s3.cert.file` and `-s3.key.file`; 1.2 and 1.3 work, 1.1 is refused; the inner parts have no TLS and stay on 127.0.0.1. **Versioning:** works; off by default; a deletion of each version leaves nothing. **Object lock:** works, only for a bucket that was made with it. With `COMPLIANCE` also the key with all rights cannot delete a version or make its time shorter. With `GOVERNANCE` it can. Open: the lock stops S3 clients, not a person who can reach the volume or the inner parts; object lock at the final host of the storage | Before the gate |
| Quarkus: reload of certificates, metric labels for unknown paths | Slices B09, B12 |
| The steps for Windows in `deploy/local/README.md`. Steps 1 to 3 work in Git Bash with Docker 29.8.0, tried by hand on 26.12.2026: `init.sh`, the build in a container, start, stop with and without the data, and the login with password and one-time code. The own Chrome window of step 4, the set-up, a lock and an unlock work on Windows 10 in English and German, with a script that clicked. On 27.12.2026 the owner did the login with the second factor, the set-up and an unlock by hand, in Chrome on Windows 10 at commit `5e1cd0af`, and it worked. Two places of the set-up were not clear (artyomsv/scrivener#1197). It is not known if the person also printed the recovery key or opened the vault with it, so this try does not prove these two. `curl` accepts the local CA. Start checks 8 to 10 pass, also with swap on in Docker Desktop. Open: the CA in a browser of Windows, a real phone and password app, a restart of Docker Desktop, a computer that has none of the images yet, and Ubuntu under WSL 2 | Follow the steps by hand on Windows |
| Which proxy `vault-service` trusts in the local stack. It has the name `web-proxy`, and nothing reads the address of the client yet | First function that uses this address |
| PostgreSQL gives up the instance lock of a dead computer after about 25 s, and the old instance stops before that (section 13). The settings are sent, but no test cuts the network | Two pods on two nodes, slice B14 |
| Smallest Keycloak right that can delete a user. Found with Keycloak 26.7.0, 25.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51728638061)): the permission `manage` for users, only for `docvault-accounts`. It reads no user and gives no role. It can also set a password: Keycloak has no smaller right ([part 09, section 11.1](spec/09-build-deploy-operate.md#111-clients)). The class `LoginDeletion` uses it, with a test at the real Keycloak (`KeycloakDeletedLoginTest`). Open: the step of the account deletion that calls it | E14-10 |
| Nothing between the service and Keycloak blocks `DELETE` only below `/admin/realms/<realm>/users/`. Such a filter, with the answer 403 or 404, lets the test request through, so the service would say "gone" for a login that is still there. A filter for the whole method is seen: the test request is a `DELETE` too, measured with Keycloak 26.8.4 ([run](https://github.com/artyomsv/scrivener/actions/runs/53195246256), [part 09, section 11.1](spec/09-build-deploy-operate.md#111-clients)) | An operator looks at the way to Keycloak before the first deletion of an account |
| The service sees that Keycloak is the one of its own stage before it believes "this user is gone". Today only the secret of `docvault-accounts` proves it. The name and the address of the realm are the same after a wrong address, and nobody has measured whether this client can read the internal ID of the realm. Until then each stage needs its own secret ([part 09, section 11.1](spec/09-build-deploy-operate.md#111-clients)) | E14-10 |
| Core dump limit 1 in a pod, and no dump on the host after the crash of a Java process (section 13). With limit 0, a crashed Python worker left page content on the host, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51500228295)). Also open: a core pattern with `@` ignores each limit. This is only read in the source of Linux, so start check 10 refuses it | E02-13 |
| The chart on k3s and with gVisor (sections 14 and 15): the network rules, the start of all pods, core dumps and swap of the node, the way in with TLS passed through, and public names that pods also find. `ci/test-cluster.sh` tests kind with its own network. Also open: `vault-service` trusts only the pods of `web-proxy`, and a back-channel logout in a cluster | E36-10, E17-29, first stage |
| Signature job with `freshclam` and `sigtool` (section 14.4). Loading and checking work in the trial with ClamAV 1.4.6, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51490953600)). The job of the local stack has ClamAV 1.4.7 and its own tests (`ci/test-signatures.sh`). The full run loads and checks a real set, 27.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52109540574)). Open: the answer 429 of the servers (that `freshclam` then ends with 0 is only read in its source), and the job in a cluster | Slice B17 |
| After a restore, a person with an old vault code or recovery key understands what happened (01, section 6.2). The service tells it in the access log and in `GET /api/vault`, and no page shows either yet. A replacement of an old method in the browser was tried only with the flag `key-change`, in a test | The pull request that turns on the flag `key-change` |
| After a restore, no deleted record is back. `ci/test-restore.sh` shows it for documents, with both lists. When an entry is missing, the script names the record if the old database answers, and no tool deletes it then. When the old database does not answer, nobody sees it | A tool for records without an entry; the nightly restore test, artyomsv/scrivener#329 |
| A false entry never comes into the new delete list. When the old database answered a start of `restore lists --real` and is gone later, the script asks (`old_database_gone`). Known gap: after only starts without `--real` it does not know this, because such a start writes nothing. The same after a restore that begins again in a new database, until the old database answers there too. Then it takes a false entry that is in both lists, and only R03, section 7 warns of it. After a yes to the question the person must have deleted the entry by hand | Not planned |
| After a restore, each vault can be opened. `restore-check.sh` finds a missing method, key or login. A changed key or check value shows only at the first unlock of the person. It also does not see a document, an upload or a file whose data key is missing, and no file with the right size and a changed content | Not planned: only the vault key proves it |
| `restore-check.sh` with many rows and files, in a cluster, and with a deleted account whose login Keycloak deletes late. CI plants each fault on the local stack, with one real document (`ci/restore-check-cases.sh`) | The nightly restore test, artyomsv/scrivener#329 |
| The entry `restore_test` reaches the alarm "Restore test old" and the operator page. The service does not read the status file yet | The alarm rules, slice B18 |
| A person can do a whole restore with R03, also at night. Only CI has done its steps, with three small documents. The time target of 8 hours is not measured | The owner does R03 once on the local stack, before the first real papers |
| The restore works in a cluster. `restore.sh`, `mark-storage` and `confirm-delete-list` need a pod that a person makes by hand. The chart has no job for them, and nobody has tried it | A job in the chart, noted in artyomsv/scrivener#327 |
| The dumps of a backup come from our job. The script finds dumps of two runs and a changed file, but nothing signs a backup. Who can write at the backup place and has the public key can make another good-looking run | A second place that nobody can change, or a signature |
| `pg_dump`, `age` and `rclone` as a stream without a disk file. Works with a `TEST-` dump of `docvault` and the local S3 (`ci/dump-stream-cases.sh`), 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51664658537)). The object opens with a test key and has the same hash. While the three programs ran, no file in memory, no open file and no changed file of Docker held the marker; the same search found a planted copy in each place. When `pg_dump` dies, a cut dump is stored without its `.sha256`. The job `backup.sh` does the same for `docvault` and `keycloak` in one run (`ci/backup-cases.sh`), 25.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51706477604)). A backup of the whole stack, with the real tables of Keycloak and an open session, holds no marker and no session row, and opens only with the offline key (`BackupCopyTest`), 25.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51845414577)). Open: the same after a real flow with documents, the real backup place, the copy of more than about 100 objects. Reading back, deletion by age and the extra dump work with a moved clock (`ci/backup-keep-cases.sh`), 25.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51752238499)); open: a deletion after real 34 days, and a storage that keeps versions or has object lock. The tests do not look at swap | Slice B15 |
| GitHub rules and prices for a private repository | Before the change |
| The steps of a person after a stop of the backup (R02). CI runs the commands `look` and `confirm` on the local stack. On 01.01.2027 its steps for a loss (section 2) and for a foreign file below `stop/` (section 4) were tried by hand on a local stack with only the storages and the jobs (artyomsv/scrivener#1511). Open: the same in a cluster, with the service running, and with a key that lacks a right. Also open: the mark `stop/mark` at the real backup place, with its rights, its object lock and its rules that delete by age | By hand before the first real papers, artyomsv/scrivener#1451. The place: artyomsv/scrivener#318 |
| Admission tool for signed images; signature volume on several nodes; passing TLS through the ingress of the chosen host | Before D10 |
| A password app fills in the vault code on a page with a certificate warning (section 8). No result yet ([record](spikes/spike-1-vault-code.md)). The runbook installs the CA first | Spike 1 |
| Support of google-java-format for Java 25 (section 4) | Slice B02 |
| Runbooks R06 and R09: the ways to change a secret, and the reset of a login in the admin console of Keycloak. Only `create-user.sh` runs in CI | By hand on a `TEST-` stack, then T-MAN-04 |
| How much faster Keycloak answers for a locked login than for a wrong password (part 09, section 11.3). Its code answers before it calculates the hash of the password, so a stranger could see the lock in the time. The same code shows the field for the user name again when a fresh login is locked, and hides it after a wrong password. Read in the sources of 26.7.0 and 26.8.4, not measured and not seen in a browser | A measurement with a `TEST-` user in the real Keycloak |
| The report to the FDPIC in R06 is our own reading of the law and of the guidelines, 25.12.2026 | Lawyer (E31-24) |

### Part 10: Testing and quality

Source: [section 22](spec/10-testing-and-quality.md#22-not-verified).

| Point | Closed by |
|---|---|
| Filling of the vault code by other password apps, in Firefox and on Android; on `app.localhost`. No result yet: tests by hand are open ([record](spikes/spike-1-vault-code.md)) | Spike 1, steps 2 and 4 |
| A password app may offer to save a vault code that is only half typed, when the person changes to the fields of the recovery key on the unlock page | By hand, with the test of the password app (T-MAN-01) |
| Same unlock key in the browser and in Java. `ci/component-page.sh` finds the values V1 and V2 of 01, section 21.2 in Chromium, and the Java tests find the same ones (T-CRY-07). The spike code also passed in Firefox and in WebKit on Linux ([record](spikes/spike-1-vault-code.md)). Open: the product code in these two, and the devices of D15 | Spike 1, step 7 |
| Test identities with a `sub` claim in Quarkus 3.40 | Slice Q03 |
| Reading all registered routes at test time in Quarkus | Slice Q03. Second way: the OpenAPI file alone |
| Access to container layers and the daemon folder on a CI machine | Slice Q08 |
| A stolen copy opens nothing. Proven for the databases, the stored files and all secrets of the local stack, with the records that the app makes today (T-CPY-02). Open: the raw data folder and the write-ahead log, old versions of files, the images, and the markers of all record types | artyomsv/scrivener#644 |
| The same for the results of jobs, `value_set`, `frozen_filing`, `index_snapshot` and `old_vault_key`, which have no row in the test, for a private key of an unlock method that is stored open, and for a key in the middle of a longer value | artyomsv/scrivener#645 |
| gVisor in kind | By hand on k3s until then |
| Permission to store official samples in a public repository. No clear permission found on the sites of 6 offices, 24.12.2026 ([list](../testdata/official/SOURCES.md#what-the-sites-say-about-reuse)) | Lawyer or office; until then the script loads them |
| All pass marks and times with (T) | Spikes and section 15 |

### Part 11: CI, images and release

Source: [section 16](spec/11-ci-cd-and-release.md#16-not-verified).

| Point | Closed by |
|---|---|
| All tools of section 13 in this repository | CD01 |
| Limit of jobs at the same time and cache limit for this account. GitHub documents 40 jobs for the Pro plan, which the account has since 24.12.2026, and 20 for the Free plan. Counted once after the change: 34. Measured on 24.12.2026, 15:38 to 17:40 UTC, from the times of 571 jobs of 114 runs: max 19 at the same time ([run](https://github.com/artyomsv/scrivener/actions/runs/51622098730)). Up to 43 jobs waited, and at that moment only 7 ran. So a job can also wait below the limit. The cache had 8.4 GB. Open: the exact numbers and the reason for this wait, because other repositories of the account share the limit and were not measured | A week with more runs, section 14 |
| `java-fast` needs max 8 minutes in 10 runs in a row, and a change of only a module starts only the comparison of the jar bytes in `java-build`. With all its steps, `java-build` stays below 7 minutes. This is the warning value: from 440 s (7:20), its limit of 11 minutes is no longer more than 1.5 times the time. The pull request that made this job switches on everything, so it cannot show the point about a module. `ci/test-job-scripts.sh` tests the paths | The first 10 runs after the merge (artyomsv/scrivener#1580) |
| The weekly report of `pipeline-numbers.yml` on GitHub: the token may read the runs, 300 calls fit into the time limit, and `github-actions[bot]` writes both issues. The self-test uses a small program instead of GitHub | First Monday after the merge, and the first warning in two weeks in a row |
| The workflow token can create and link each package without a step by hand. Two pages of GitHub do not agree if a new package of a workflow is public at once or private at first (part 11, section 4.12). We count on public at once | The first push (CD17) |
| Each foreign part of the images may be public. **Not yet:** `ci/licences/system` has parts with copyleft that need their source code from us, two with "public domain", and the packages of Alpine come without their licence texts. `docproc` also has `liblzma` inside of Pillow. Its licence is "public domain", and `ci/licences/permitted` permits this only for tools. **Question for the lawyer:** may we give this file to others? Until the answer, no image with it goes public (artyomsv/scrivener#364) | A decision how we give source code and texts, and a lawyer |
| Dependabot updates npm: its run of 24.12.2026 stopped at the time limit of 55 minutes. The last command, `npm install typescript@7.0.2 --force`, wrote nothing more after some seconds. The cause is not known ([run](https://github.com/artyomsv/scrivener/actions/runs/51644916537)) | Next run on a Wednesday |
| Dependabot offers patches of Quarkus 3.40. That it leaves out 4.0.2 for the BOM and the plugin was seen on 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51644914552)) | First patch of 3.40 after this day |
| The changelog gate skips the run on `master` after the merge of a pull request of Dependabot: GitHub names `dependabot[bot]` as the author of the squash commit. For the pull request itself this was seen on 24.12.2026 ([job](https://github.com/artyomsv/scrivener/actions/runs/51642725101/job/159629112037)) | First merge of a pull request of Dependabot |
| Gradle compares files from a restored cache with the hashes in Git. The jobs of `ci.yml` and `images.yml` still restore one | E35-07, which decides about these caches |
| A cache of GitHub writes a file outside of its folder on a machine of GitHub (section 4.10). Read in the code and tried by hand with `tar`, not on GitHub. The jobs of T-ARC-48 restore none, except the signatures. Open for `ci.yml` and `images.yml` on `master` | Not planned |
| Time of `build` on `master` without a cache of GitHub (section 4.4) | First run of the job, E35-06 |
| Nobody has started the dev mode of Quarkus since its web page (Dev UI) is left out of the libraries (`docvault.quarkus-service`). The build and the tests do not use it | First start of the dev mode by a person |
| A pull request with only documents ends `images gate` in less than 1 minute | First such pull request after the merge |
| Scan of the parts lists finds the same as the scan of the real images. For a test image it does (`ci/test-image-scan.sh`). For our three real images both had no finding on 26.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51890871909)), so this shows no difference and not much more. Since the scan knows Python and Java, `vault-service` has two findings ([run](https://github.com/artyomsv/scrivener/actions/runs/51954074446)). Open: a scan of its parts list that finds the same two | CD22 |
| `foreign_critical` at a real tag. Dry runs with the real scanner work, 1.1.2027: four images and the accepted fault of PostgreSQL ([run](https://github.com/artyomsv/scrivener/actions/runs/53104690075)). With a limit of 1 hour the real list of faults was too old, and the run was red with exit code 2 ([run](https://github.com/artyomsv/scrivener/actions/runs/53104701033)). Open: a tag, where the fault stops the release, and where the other checks need longer because they have a candidate | First release |
| `release.yml` with a real candidate, a real full run with digests, public images and a tag. The dry run works, 26.12.2026 (same run). GitHub accepts `queue: max`; that three tags in a row wait for each other was not seen | First candidate, first release |
| Five machines with 2 runs each need less than 180 s for about 40 browser tests (section 7.7). Three machines did share the 10 runs on 26.12.2026, and 22 tests were too many for them | First pull request with 17 or more changed browser tests |
| `ci/release-pr.sh --real` and `ci/release-tag.sh` with GitHub, and a dry release by a person with only the runbook. The owner made a dry release on 27.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52045617531)), but with a file for a double click and not with the runbook. This file is now `ci/release-practice.cmd`, with small changes. The self-test uses a folder and small programs instead of GitHub, and a small program instead of the hook. So the real secret scan and file guard have not seen a release commit | First dry run by the owner with the runbook, first release |
| Signature with a hardware key on the machine of the owner, and that `ci/release-verify.sh` accepts it | CD23 |
| One-time code only once, and making a second factor through the admin API of Keycloak. Both work with Keycloak 26.7.0, 25.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51787928948)): the request that makes a user can hold a known key, and a second request takes away the task to set one up. A second login with the same code is refused in the browser. The login tests passed 20 times in a row. `ci/browser-set.sh` runs them for each image input. Open: a user without a role is refused, because no path needs a role yet | First path that needs a role |
| The update from Keycloak 26.7.0 to 26.8.4 with a real installation. `ci/test-keycloak-update.sh` does it on the local stack with one `TEST-` user. Open: the steps in the admin console, many users, and the way back with a restore (runbook R10) | Before the first update of an installation with real logins |
| `COPY --link` on a new base keeps our layers. With the builder of the Docker daemon it does not: each layer got a new ID, also with equal files, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51578566869)). Open: another builder, and fixed times in the layers | CD18 |
| Time until a mounted file with the version is visible in a running pod. On kind it was 82 s, measured once, 25.12.2026 ([job](https://github.com/artyomsv/scrivener/actions/runs/51789771146/job/160111874478)). `ci/test-cluster.sh` prints it in each run. Open: k3s | E36-10 |
| ClamAV with a very small signature file. An own signature works without the age option, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)). Open: a signature for the EICAR text, and the age check without a dated file | Step 3a |
| Size of `docproc`, and time to load it. The trial image with three OCR engines has 2,730,924,562 bytes, not compressed, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)). Open: the compressed size and the time | Spike 2 |
| GitHub rules and prices for a private repository | Before the change |
| `ci/push-check.sh` before a real push. It runs on pull requests; `build` and `bases.yml` do not exist yet. It does not see a secret that is packed in another way than its list of archives, or that is a picture. It also does not see a new file of somebody else in a folder that a wide row permits: `usr/local/bin/*`, `usr/local/lib/python3.*/**` and `opt/java/openjdk/**` in `ci/push-check.rows`. The content of such a file is searched, but not for the path of the home of a person | First push, E35-06 and CD19 |
| `ci.yml` and `images.yml` start at night and by hand with all jobs, and `watch.yml` reports a red night. The self-tests use a small program instead of GitHub, and a workflow can start by hand only when its trigger is on `master` | First night, and the first start by hand |
| All times and sizes with (T) | First 20 runs, section 14 |
| `watch.yml` on GitHub: the token may read the runs and the cache, and `github-actions[bot]` opens and updates the issue. The self-tests use a small program instead of GitHub | First day after the merge, and the first fault |
| The local hook needs less than 2 s for a good fragment on Windows. A commit on a CI machine took 0.7 to 0.8 s, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51568652261)). On one Windows computer the secret scan alone took 3.1 s and the check of the fragments 0.7 s | A faster start of the secret scan |
| `ci/find-candidate.sh` with a real candidate. Its self-test uses a small program instead of GitHub | CD18 |
| The weekly run of `security.yml` runs every scan | First Monday after the merge |
| The weekly run of `official-samples.yml` starts and loads all files but the one of Bern. This one was checked by hand on 26.12.2026 (section 4.11) | First Tuesday after the merge |
| An older version accepts newer Flyway files in the database and changes nothing (section 11.6). It works with one planted row in the history, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51527325367)). Open: with a real older image | T-OPS-06, way back |

### Outside the parts

Questions for lawyers, offices and providers are in [decisions.md, section 5.3](decisions.md#53-not-verified), and in [compliance.md, section 6.6](compliance.md#66-not-verified).
