# Specification: shared contracts

Status: design phase, 23.12.2026. No code exists. Numbers with (T) are targets that we propose. They are not measured. "Not verified" marks a fact that nobody tested.

This file fixes the names, states, paths, codes and limits that all parts of the specification use. A part may explain them. A part may **not** rename, add or drop them. If a part needs a change, change this file first (section 19).

Contents: 1 Parts and owners. 2 Glossary. 3 Modules. 4 Stack. 5 Naming. 6 IDs and basic types. 7 Tables. 8 REST. 9 States. 10 Jobs. 11 Errors. 12 Polling. 13 Configuration. 14 Limits. 15 UI pages. 16 Core and pack. 17 Shared crypto names. 18 Access log actions. 19 Changes and open decisions.

---

## 1. Parts and owners

| Part | Owns (the only place with the details) | Does not own |
|---|---|---|
| [01-keys-and-sessions.md](01-keys-and-sessions.md) | Suite 1 in detail, byte formats, check data (AAD), HKDF labels, key pairs of unlock methods, method list check value, first run steps, unlock protocol, form of the vault code and of the recovery key, fresh check, Keycloak login and logout, vault session, open vault in memory, lock, CSRF rule, key change, "lost or stolen", crypto of the job packet and the job result | SQL of its tables (02), page design (08) |
| [02-data-model.md](02-data-model.md) | All columns, types, constraints, indexes, Flyway files, database roles and grants, row-level security, the `Sql` helper, JSON format of each locked record, format versions, S3 object layout, padding, the test that compares columns with architecture.md 4.9, retention and deletion order in SQL | Meaning of states (this file) |
| [03-api.md](03-api.md) | Request and response bodies of all `/api` paths, headers, paging, idempotency, version conflict, error mapper, response headers, OpenAPI file, polling endpoint, endpoint list for the isolation test | `/internal` and `/job` bodies (04) |
| [04-jobs-and-sandbox.md](04-jobs-and-sandbox.md) | Job engine: claim, lease, tries, result intake order; `/internal` and `/job` bodies; job packet and result fields; runner; Docker and Kubernetes sandbox; network walls and probe; proof of the sandbox; gateway (both routes, request schema, token counting); resource limits; `docproc` and `agent` image contents | What OCR extracts (05), prompts and tools (06), key formats (01) |
| [05-documents-and-search.md](05-documents-and-search.md) | Upload stream, file checks, scan and OCR work, page images, text layout format, split, duplicates, value model and checking, document list, Lucene index, German text rules, export of the vault, deletion of documents | Which fields a tax paper has (07) |
| [06-ai-analyst.md](06-ai-analyst.md) | AI provider interface, consent texts and rules, cost budget and price list, value reading call, split call, agent loop, the five tools, answer format, checker, year analysis, proposals, open questions, corpus (sources, approval, signature, release), quality test set for AI | Gateway code (04), tax content (07) |
| [07-tax-pack-zurich.md](07-tax-pack-zurich.md) | Pack `ch-zh-tax`: document types, fields, extraction instructions, checklist, overview, findings, return fields and calculations, fill guide content, eSteuerauszug, list of official sources, tax words in both languages | The pack interface (this file, section 16) |
| [08-user-interface.md](08-user-interface.md) | All pages, flows, components, texts, formats, tokens by name, keyboard, screen reader, small screens, client state, lock behaviour in the browser, browser crypto call sites, translation files | API bodies (03) |
| [09-build-deploy-operate.md](09-build-deploy-operate.md) | Repository layout, Gradle build, images, CI, security scans, compose files, Helm chart, network policies outside the sandbox, Keycloak realm, TLS certificates, secrets, logs and metrics, alarms, backup and restore, runbooks, admin page data for the operator, small build steps | Tests themselves (10) |
| [10-testing-and-quality.md](10-testing-and-quality.md) | Test levels, architecture tests, isolation test, stolen copy test, canary test, crash tests, browser tests, accessibility, performance targets, test data rules, spikes 1 to 3 in detail, trace from requirement ID to test | Build of CI (11) |
| [11-ci-cd-and-release.md](11-ci-cd-and-release.md) | Workflows, required checks, how end-to-end tests run, changelog fragments, image build and promotion, release and hand-over to the deployment. Where it differs from 09, part 11 is the newer text | Content of the checks (09, 10) |

Rule: a topic is written once, by its owner. Other parts link to it: `see 04, section "Lease"`.

Precedence: this file, then the owner part, then other parts, then `../architecture.md`. Exception: the list of readable fields is only in architecture.md, section 4.9.

---

## 2. Glossary

| Word | Meaning | Name in code |
|---|---|---|
| Vault | The locked box of one user. One user has one vault in the MVP | `vault` |
| Core | All code that knows nothing about tax or a country | `docvault.service.*` and libraries |
| Pack | A module with document types, fields, sources and rules for one use. MVP: `ch-zh-tax` | `docvault.pack.*` |
| Unlock method | The vault code or the printed recovery key. An active vault has exactly one active method of each kind | `unlock_method` |
| Vault code | Random code of 160 bits that the browser makes. The user keeps it in a password app or on paper, and enters it at each unlock. Same form as the recovery key, but with its own check group (01, section 7) | kind `VAULT_CODE` |
| Unlock secret | The 160 random bits of the vault code or of the recovery key. Never leaves the browser | `unlockSecret` |
| Unlock key | 32 bytes, made in the browser from the unlock secret with HKDF. Sent once to the server for one check | `unlockKey` |
| Method key pair | HPKE key pair that the server makes from the unlock key. Only the public key is stored | `methodKeyPair` |
| Vault key | 256 random bits. Opens all data keys and result secrets of one epoch | `vaultKey` |
| Epoch | Number of the vault key, starts at 1. A key change adds 1 | `epoch` |
| Data key | Key for one version of one part of one record | `dataKey` |
| Session secret | 32 random bytes in the vault cookie | `sessionSecret` |
| Login session | The Keycloak login of a browser (`sub`, `sid`) | - |
| Vault session | One open period of the vault in one browser. A row in `vault_session` | `vaultSession` |
| Open vault | The vault key and the index in the memory of `vault-service` | `OpenVault`, `VaultIndex` |
| Fresh check | Proof, max 2 minutes old, that the user has the vault code or the recovery key now, for one named action | `unlock_check` |
| Lock (verb, data) | Encrypt with a symmetric key (AES-256-GCM or streaming AEAD). Column prefix `locked_` | `lock`, `open` |
| Seal | Encrypt to a public key with HPKE. Column prefix `sealed_` | `seal`, `unseal` |
| Check data | Associated data (AAD) of an encryption | `aad` |
| Record | One row whose content is locked | - |
| Upload | One file that the user sent. The original never changes | `upload` |
| Document | A page range of one upload with its own meaning. A new upload has one document over all pages | `document` |
| Page set | Text, layout and page images of max 40 pages of one upload | `page_set` |
| Value | One fact from a document or a person: field, content, place, state. Requirement texts also say "fact" | `value` in a `value_set` |
| Period | One year of a vault that is handled together (for the tax pack: a tax year) | `period` |
| Return | The form of a period that the user fills in outside the app. The code name is `filing`, because `return` is a reserved word | `filing` |
| Fill guide | The page that shows each field of a return with value, calculation and source | `guide` |
| Frozen return | The copy of what was filed. Never changes | `frozen_filing` |
| Corpus | The library of approved official sources. Public data | `corpus` |
| Corpus release | A fixed, signed set of approved source versions. Each agent run uses one | `corpus_release` |
| Job | One unit of work for a sandbox | `job` |
| Attempt | One try of a job in one new sandbox. Number starts at 1 and also protects against late writers | `attempt` |
| Result secret | 256 random bits per job, stored locked with the vault key | `resultSecret` |
| Result key, output key | Two keys for one attempt, made from the result secret. The result key locks the result document, the output key locks the output parts | `resultKey`, `outputKey` |
| Job packet | Data keys, result key, output key and parameters of one attempt, sealed to the public key of the sandbox | `JobPacket` |
| Job token | One-time secret that lets one attempt ask for its packet | `jobToken` |
| Result intake | Opening, checking and storing a result while the vault is open | `intake` |
| Runner | The service `sandbox-runner` | - |
| Sandbox A / B | Work container without / with the AI route | `docproc` / `agent` |
| Gateway | The only way out of a sandbox. One per sandbox | `gateway` |
| Unit | One sandbox plus its gateway | `unit` |
| Checker | Code in `vault-service` that tests an answer of the agent | `AnswerChecker` |
| Consent | Stored approval of the user for one provider and one purpose | `consent` |
| Gate | Step 6 in architecture.md 4.12, before the first invited household | - |

Do not use: "blob", "tenant", "zero knowledge", "end-to-end encrypted", "certified".

---

## 3. Modules and packages

The product name can change (D13). So no module, package, table, path or configuration key holds it. The neutral code name is **`docvault`**. The product name exists only in the text key `app.name` and in the configuration key `docvault.brand.name`.

### 3.1 Build modules

| Module (folder) | Kind | Package | Job | May depend on |
|---|---|---|---|---|
| `vault-crypto` | Java library, no framework | `docvault.crypto` | All crypto: suites, HPKE, locks, streaming, HKDF, check data. The padding frame (02, section 11) | JDK, Tink |
| `job-contract` | Java library, no framework | `docvault.job.contract` | Job types, failure codes, limits, JSON Schemas of packet and results (`contract/v1/*.schema.json`), also read by `docproc`. The five tools and the answer schema of the agent (`contract/v1/tools.json`, `agent-answer.json`). The pure `Calculator` (`docvault.job.contract.calc`), used by `agent` and by the checker | JDK |
| `pack-api` | Java library, no framework | `docvault.pack.api` | Interface between core and pack (section 16) | JDK |
| `pack-ch-zh-tax` | Java library, no framework | `docvault.pack.chzhtax` | Pack "Swiss tax, Zurich" | `pack-api` |
| `text-index` | Java library, no framework | `docvault.text` | Lucene analyser rules, index and query building, `QuoteNormaliser`, `PassageSplitter` | JDK, Lucene |
| `vault-service` | Quarkus service | `docvault.service` | See 3.2 | `vault-crypto`, `job-contract`, `pack-api`, `text-index`. The pack only as `runtimeOnly` |
| `sandbox-api` | Java library, no framework | `docvault.sandbox` | `SandboxRuntime`, records, contract test for all arms, fake arm for tests | `job-contract` |
| `sandbox-docker` | Java library | `docvault.sandbox.docker` | Docker arm | `sandbox-api`, docker-java |
| `sandbox-k8s` | Java library | `docvault.sandbox.k8s` | Kubernetes arm and cluster check | `sandbox-api`, fabric8 client |
| `sandbox-runner` | Quarkus service | `docvault.runner` | Asks for jobs, runs units, reports | `sandbox-api`, `sandbox-docker`, `sandbox-k8s`, `job-contract` |
| `sandbox-probe` | Java program, JDK only | `docvault.probe` | Proves the network walls before the work starts | JDK |
| `gateway` | Java program, no framework | `docvault.gateway` | AI route and job route | JDK, `job-contract`, Jackson core (JSON reader and writer only). For tests: `fake-ai` |
| `agent` | Java program | `docvault.agent` | Sandbox B: value reading, split proposal, agent loop, five tools | `vault-crypto`, `job-contract`, `text-index`, LangChain4j |
| `docproc` | Python program (no Gradle code) | `docproc` | Sandbox A: virus scan, parsing, OCR, page images. Also the offline command `corpus-text` for the corpus editor (06) | Tink for Python, docling, RapidOCR, ClamAV |
| `ui` | npm project | - | Web app | npm only |
| `web` | nginx image | - | Serves `ui`, proxies `/api` | output of `ui` |
| `arch` | Java tests | `docvault.arch` | Architecture tests, read files as text. The annotation `@Covers` for the tests of all modules; the plugin `docvault.test-tier` adds it (10, section 1) | JUnit, SnakeYAML for the workflow files |
| `fake-ai` | Java library for tests | `docvault.fakeai` | Fake AI provider: chat completions over TLS, answers from a script (10, section 13) | JDK |
| `stack-tests` | Java tests | `docvault.stack` | Black-box tests against a running stack | JUnit, HTTP client, `fake-ai`, no product module except `vault-crypto` for the stolen copy test |
| `e2e` | npm project | - | Browser tests | Playwright |
| `build-logic` | included Gradle build | - | Convention plugins | - |

Hard rules, each with a test in `arch`:

1. No module depends on `vault-service` or `sandbox-runner`.
2. `sandbox-runner`, `sandbox-*` and `gateway` never depend on `vault-crypto`. They must not be able to open anything.
3. `vault-service` does not import `docvault.pack.chzhtax`. The core has no text "tax", "zurich", "steuer", "ech-0" in code, tables or paths. The core is every Java module but the pack, `arch` and `stack-tests`, and also `docproc`.
4. Tink and `javax.crypto` only in `vault-crypto`. Exception: TLS classes (`javax.net.ssl`). In `docproc`, only the file `crypto.py` imports a library for crypto.
5. SQL and `java.sql` only in packages named `dao` and in `docvault.service.db`.
6. `vault-service` and `agent` write logs only through their own small class `SafeLog` (`docvault.service.log.SafeLog`, `docvault.agent.SafeLog`). It accepts only codes, IDs, numbers and times. `gateway` has no log but the fixed lines of `docvault.gateway.GatewayLog` (04, section 19.6).
7. `fake-ai` is test code. Other modules use it only as `testImplementation`, and no image holds it.
8. A pack and `pack-api` are pure (section 16).

### 3.2 Packages of `vault-service`

Each feature package holds its REST resource, service and records. Its SQL is in the sub-package `dao`. A feature may call the service of another feature, never its `dao`. The one type of a `dao` that all may name is `VaultRef` (02, section 5).

| Package `docvault.service.` | Job | Owner part |
|---|---|---|
| `web` | Error mapper, headers, CSRF filter, idempotency, paging, polling feed | 03 |
| `db` | `Sql` helper, transaction user, roles, migrations | 02 |
| `content` | `RecordFormat` and the padded JSON of locked records. The form of each record is in its feature package | 02 |
| `log` | `SafeLog`, request ID | 09 |
| `account` | User row, settings, `CurrentUser`, account deletion request | 01 |
| `session` | Login events, vault session, open vaults, lock | 01 |
| `vault` | First run, unlock methods, checks, key change | 01 |
| `storage` | S3 client, stored objects, locking of streams | 05 |
| `document` | Uploads, page sets, documents, values, split, duplicates | 05 |
| `search` | Index in memory, index snapshot, queries | 05 |
| `export` | Vault export | 05 |
| `pack` | Enabled packs: gives a pack, document type or field by its ID. Check of the answer schemas | 07 |
| `job` | Job engine, intake, `/internal` and `/job` endpoints | 04 |
| `ai` | Consents, provider list, prices, monthly use | 06 |
| `agent` | Runs, checker, proposals, open questions | 06 |
| `corpus` | Sources, versions, releases, signature | 06 |
| `period` | Periods, checklist, overview, returns, frozen returns | 07 |
| `deletion` | Deletion tasks, delete list, `ObjectPurge` | 05 |
| `accesslog` | Access log | 02 |
| `ops` | Operator data, runner state, start-up checks | 09 |

### 3.3 Images

| Image | Base content | Runs as | Reaches |
|---|---|---|---|
| `web` | nginx, static files | always | `vault-service` public port |
| `vault-service` | Java 25 runtime | always, 1 instance | PostgreSQL, S3, Keycloak |
| `sandbox-runner` | Java 25 runtime | always, 1 instance in the MVP | `vault-service` internal port, Docker socket or Kubernetes API, Keycloak |
| `gateway` | Java 25 runtime | one per unit | `vault-service` internal port; in unit B also the AI provider |
| `docproc` | Python, models, no network tools | one per job of sandbox A | its gateway |
| `agent` | Java 25 runtime, no shell | one per job of sandbox B | its gateway |
| `ops-tools` | Database start script, backup, restore, log clean-up. No crypto of the vault | short jobs (09) | PostgreSQL, S3 |

Foreign images: PostgreSQL, Keycloak, SeaweedFS (local, test, k3s), a daily ClamAV signature job.

---

## 4. Stack and versions

"Seen" = the version was seen in release notes, a package index or in the code of code-spire on 23.12.2026. "Check" = check the newest stable version when the build starts, then pin it. All versions live in `gradle/libs.versions.toml`, `ui/package.json`, `e2e/package.json`, `docproc/requirements.txt`, `docproc/dev/requirements.txt` (Ruff, mypy and pytest), `tools/test-files/requirements.txt`, `deploy/images.lock` (digests) and `ci/tools.lock` (programs of the checks, and the JDK, Node and Python of CI).

| Item | Version | Status |
|---|---|---|
| Java | 25 (Temurin) | Seen |
| Gradle | 9.9.4, with `distributionSha256Sum` | Seen |
| Quarkus | 3.40 LTS, newest patch, not 3.41 or 4 (part 09, section 3.2) | Seen; patch: check |
| Tink Java | 1.24.0 | Seen |
| Tink Python | 1.16.1. Has HPKE and streaming AEAD, works with Tink Java 1.24.0 ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)) | Seen |
| Lucene | 10.6.1 | Seen |
| LangChain4j (`langchain4j-open-ai`) | 1.24.1. Low-level `ChatModel` only, automatic tool execution off, retries 0 | Seen |
| AWS SDK for Java, S3 | 2.61.4 | Seen |
| docker-java | 3.7.1 | Seen |
| fabric8 Kubernetes client | from the Quarkus BOM | Check |
| JUnit / Testcontainers / WireMock | 6.1.3 / 2.0.5 / 3.13.2 | Seen |
| Spotless, Error Prone | newest | Check |
| PostgreSQL | 18 (18.4 seen) | Seen |
| Keycloak | 26.8.4, one version in all stages | Seen |
| SeaweedFS | 4.58 | Seen; TLS, versioning and object lock work |
| nginx | official image `nginx` 1.30.9, Alpine, slim | Seen |
| Node | 26 (26.15.0) | Seen |
| React / TypeScript / Vite | 19.3.1 / 7.1.2 / 8.4.5. TypeScript 7 checks the types. ESLint needs the program interface of TypeScript 6, so 6.0.3 is there only for ESLint and for `openapi-typescript` | Seen |
| Python of `docproc` | 3.13.18, the same number in `ci/tools.lock` and `deploy/images.lock` | Seen |
| docling, RapidOCR, ClamAV | newest stable; the models of RapidOCR in the image. RapidOCR 3.10.1 was measured (spike 2, [record](../spikes/spike-2-ocr.md)). ClamAV: only 1.4.6 was tested, `freshclam` recommends 1.4.7 | Check in spike 2 |
| React Router / TanStack Query | 8.5.5 / 5.108.9 | Seen |
| React Aria Components | 1.23.0. Works with the strict CSP after two small changes (08, section 21) | Seen |
| Lingui (`@lingui/core`) | 6.13.0. Works with the strict CSP. Second choice: i18next | Seen |
| openapi-typescript | 7.13.0. Does not start with TypeScript 7, so it uses 6.0.3 (part 03, section 16) | Seen |
| QR code library for the recovery key: draw a code | uqr 0.1.3, MIT. Works with the strict CSP (spike 1, [record](../spikes/spike-1-vault-code.md)). It is only for drawing | Seen |
| QR code library for the recovery key: read a code | qr 0.7.2, MIT or Apache-2.0, only `qr/decode.js`. **It sees the recovery key: an independent reader reads the whole code of each version and compares it with the source of its release, before the version here changes** (08, section 5) | Seen |
| Vitest / Playwright / axe for Playwright | 5.1.2 / 1.66.1 / 4.14.1 | Seen |
| ESLint / typescript-eslint / Prettier | 10.17.0 / 8.77.0 / 3.10.3 | Seen |
| Helm, kind, scanners | see part 09 | Check |

Libraries that Quarkus brings with a known security fault get a forced newer version, one line with a reason and a date.

Not used: Kafka, event store, Spring, JPA or Hibernate ORM, Lombok, Tailwind, a runtime CSS-in-JS library, a PDF viewer in the browser, a service worker, any CDN or third-party script.

---

## 5. Naming rules

| Thing | Rule | Example |
|---|---|---|
| Java | 4 spaces, explicit types instead of `var`, records for data. A record with content has the line `// holds content` before it, overrides `toString()` and shows only IDs and sizes (T-ARC-13) | `DocumentId`, `UploadService` |
| TypeScript | 2 spaces, `interface` for object shapes | `interface JobView` |
| DAO classes | `<Record>Dao` in package `dao` | `UploadDao` |
| Tables, columns | singular, snake case. Times end in `_at` (`TIMESTAMPTZ`, UTC, from the database clock). Sizes end in `_bytes` | `created_at`, `padded_bytes` |
| Locked and sealed columns | `locked_<what>`, `sealed_<what>`, type `BYTEA`, first byte is the format version | `locked_content`, `sealed_vault_key` |
| States, types, kinds | `UPPER_SNAKE` text in Java, SQL and JSON, the same everywhere. SQL: `TEXT` with a named `CHECK` | `WAITING_UNLOCK` |
| Error and failure codes, field codes | `lower_snake` | `vault_locked` |
| REST paths | plural nouns, kebab case, only opaque IDs. No name, year, amount, search word or field ID in a path or query | `/api/open-questions` |
| JSON fields | camelCase. A missing value is left out, never `0` or an empty text | `documentId` |
| Changing actions that are not simple updates | `POST /<record>/{id}/<verb or noun>` | `POST /api/jobs/{jobId}/cancel` |
| Text keys (UI, pack) | dotted, lower case | `error.vault_locked`, `ch-zh-tax.field.net_salary` |
| Migrations | `V<number>__<feature>_<what>.sql`. May be rewritten until the first real document is stored | `V3__job_tables.sql` |
| Images | code names without the product name | `vault-service` |
| Test data | names start with `TEST-`, leak markers with `CANARY-`, amounts CHF 0.00 or 0.01, dates 1970-01-01 | `TEST-letter.pdf` |

HTTP headers and cookies:

| Name | Direction | Meaning |
|---|---|---|
| `X-Requested-With: JavaScript` | request | Quarkus answers 499 instead of a redirect when the login is missing |
| `X-Docvault-Request: 1` | request | Must be on each POST, PUT, PATCH and DELETE under `/api` (CSRF rule) |
| `X-Docvault-Activity: user` | request | The request comes from an action of the person. Only these requests extend the idle time |
| `X-Docvault-Check` | request | ID of a passed fresh check |
| `Idempotency-Key` | request | UUID. Must be on each POST that creates a record |
| `X-Docvault-Login` | request | `loginMark` of the login that the files of the page belong to. Must be on `POST /api/uploads` (part 03, section 10) |
| `X-Request-Id` | response | UUID made by `vault-service` |
| `Cache-Control: no-store` | response | On all `/api` answers |
| `__Host-docvault` | cookie | Session secret of the vault session |
| `q_session...` | cookie | Login cookie of Quarkus, path `/api` |

---

## 6. IDs and basic types

All IDs are random UUID version 4, made by `vault-service`. JSON and URL: lower-case text form. SQL: `UUID`. Java: one record type per ID, for example `record DocumentId(UUID value)`. No ID holds a meaning or an order. S3 object names are separate random UUIDs, never a record ID.

| Type | Identifies |
|---|---|
| `VaultId` | `vault` |
| `MethodId` | `unlock_method` |
| `CheckId` | `unlock_check` |
| `VaultSessionId` | `vault_session` (public ID for the session list, not the lookup ID) |
| `ObjectId` | `stored_object` |
| `UploadId`, `PageSetId`, `DocumentId`, `SplitPlanId` | Same-named tables |
| `ValueId` | One value inside a value set. Stays the same over all versions |
| `PersonId` | One person of the household, inside the locked vault content |
| `JobId`, `AgentRunId`, `ProposalId`, `OpenQuestionId`, `ConsentId` | Same-named tables |
| `PeriodId`, `FilingId`, `FrozenFilingId` | Same-named tables |
| `SourceId`, `SourceVersionId`, `CorpusReleaseId` | Corpus tables |
| `LogUserId` | Random ID of a user in the access log |
| `RunnerId` | One start of a runner process |
| `ExportId` | One export, only in memory |

Other basic types:

| Type | Form |
|---|---|
| User | `sub` of Keycloak, text, max 64 characters. The only user key |
| Attempt | `INT`, starts at 1 |
| Epoch, record version, format version | `INT`, start at 1 |
| Page number | `INT`, starts at 1, counted in the upload |
| Year | `INT`, only in locked content |
| Money | JSON: `{"amount": "0.01", "currency": "CHF"}`. `amount` is a decimal text. Java: `BigDecimal`. Never a floating-point number |
| AI cost | `BIGINT` micro-CHF: 1 CHF = 1,000,000. Column and field names end in `_micros` / `Micros` |
| Time | JSON: ISO 8601 in UTC, for example `1970-01-01T00:00:00Z` |
| Date | `1970-01-01` |
| Place on a page | `{"page": 1, "box": [x0, y0, x1, y1]}`, numbers from 0 to 1, from the top left corner of the upright page |
| Language | `de` or `en` |
| Pack ID, document type ID, field ID | Text from the pack, for example `ch-zh-tax`, `ch-zh-tax.salary_certificate`. Only in locked content, request bodies and responses |

---

## 7. Database tables

One PostgreSQL database, five schemas. Part 02 owns the columns. The list here is complete: a new table needs a change here.

Access column: **V** = row-level security by vault. **U** = row-level security by `sub`. **P** = public data, no row rule. **S** = system data, no user content. **+W** = the worker role can read or change named readable columns for background work.

| Table | Package | Access | Purpose |
|---|---|---|---|
| `vault.app_user` | `account` | U | One row per user: `sub`, `LogUserId`, language, monthly AI limit, account state |
| `vault.vault` | `vault` | V+W | The vault: owner, state, epoch, check value of the method list, locked name and persons |
| `vault.unlock_method` | `vault` | V | The vault code and the recovery key: one row each, with the sealed vault key. A second row of a kind only during its replacement |
| `vault.old_vault_key` | `vault` | V | Old vault key, locked under the new one, during a key change |
| `vault.key_change` | `vault` | V | State and progress of a key change |
| `vault.data_key` | `vault` | V | Locked data keys: record type, record ID, part, version, epoch |
| `vault.stored_object` | `storage` | V+W | One row per S3 object with vault content |
| `vault.upload` | `document` | V | One uploaded file |
| `vault.page_set` | `document` | V | Text, layout and images of max 40 pages |
| `vault.document` | `document` | V | Page range with type, year, person, issuer |
| `vault.value_set` | `document` | V | All values of a document. One row per version; old versions stay |
| `vault.split_plan` | `document` | V | Proposed split of an upload and the decision |
| `vault.index_snapshot` | `search` | V | Locked list of index files and index version |
| `vault.job` | `job` | V+W | Work for a sandbox |
| `vault.job_attempt` | `job` | V+W | One row per attempt: vault ID, runner, token hash, public key, times, end code, token counts |
| `vault.job_result` | `job` | V+W | Locked result that waits for the intake |
| `vault.consent` | `ai` | U+W | Consents, given and taken back |
| `vault.ai_month` | `ai` | U+W | Tokens, cost and reserved cost per user and month |
| `vault.agent_run` | `agent` | V | Question, approved documents, answer, checker result |
| `vault.proposal` | `agent` | V | One proposed change and its decision |
| `vault.open_question` | `agent` | V | One open question with its history |
| `vault.period` | `period` | V | One year: year number, pack, checklist marks |
| `vault.filing` | `period` | V | The return of a period: own entries, calculation, state |
| `vault.frozen_filing` | `period` | V | Frozen copy and receipt |
| `vault.deletion_task` | `deletion` | U+W | Steps of an account, period or object deletion |
| `vault.idempotency_key` | `web` | U+W | Answers of create requests for 24 hours |
| `vault.mail_outbox` | `account` | U+W | Mail to send (FR-93, priority S; not in the MVP) |
| `session.vault_session` | `session` | U+W | Vault sessions. `UNLOGGED` |
| `session.unlock_check` | `vault` | U+W | Unlock checks and fresh checks. `UNLOGGED` |
| `corpus.source` | `corpus` | P | One official source: publisher, URL, jurisdiction |
| `corpus.source_version` | `corpus` | P | One file of a source: fields of FR-51, hash, state, signature |
| `corpus.corpus_release` | `corpus` | P | Signed list of approved source versions |
| `corpus.corpus_event` | `corpus` | P | Who uploaded, approved or withdrew, and when |
| `audit.access_log` | `accesslog` | U by `LogUserId`, insert only | Access log |
| `ops.runner_state` | `ops` | S | Last sign of life, version and signature age of each runner |
| `ops.installation` | `storage`, and `deletion` for the mark of a restore | S | The ID of this installation, for the marker of each bucket, and the mark of a restored database. One row, no user content, so no row-level security |
| `ops.unknown_object` | `storage` | S | Since when an object in the bucket has no row. Random names, no user and no vault, so no row-level security |
| `ops.flyway_schema_history` | `db` | S | Flyway |

Database roles:

| Role | Rights |
|---|---|
| `docvault_migrate` | Owns all schemas and tables. Used only by Flyway |
| `docvault_app` | Default role of `vault-service`. No ownership, no BYPASSRLS. `audit.access_log`: INSERT and SELECT only |
| `docvault_worker` | Second pool of `vault-service` for work without a user. Only the tables with +W and `ops`, only named columns, never a `locked_` or `sealed_` column |
| `docvault_logclean` | Only DELETE on `audit.access_log` older than the retention time. Used by a separate clean-up job |
| `docvault_backup` | Read only, with BYPASSRLS, for `pg_dump`. Used only by the backup job, never by the application |

The role `keycloak` owns the database `keycloak` and has no right in ours. `keycloak_backup` may read that database, but not ours, for the backup job (part 09, section 10.1).

Names for row-level security: setting `docvault.sub` (set with `set_config(..., true)` in each transaction), function `vault.may_access(vault_id uuid)`. Two kinds of work run without a request of the user and still set `docvault.sub`: work for an open vault (job packet, intake, key change, index save) takes it from the open vault in memory, and a deletion takes it from its `deletion_task` row. No other code may do this.

S3 buckets (names from the configuration):

| Bucket | Content |
|---|---|
| `vault` | Locked objects of all vaults, and the marker `installation.json` |
| `corpus` | Official files and their text. Readable |
| `control` | The marker `installation.json`, the delete list and the state of the last backup (`ops/backup-status.json`), and the request for an extra backup (`ops/backup-request.json`). Not in the normal backup |
| `audit` | Daily copy of the access log, write-once. From the gate step |

---

## 8. REST resources

Base: one origin, prefix `/api`. JSON unless the table says "raw". Part 03 owns the bodies.

**Minimum state** (column "State"):

| Code | Meaning |
|---|---|
| `A` | Anonymous |
| `L` | Logged in |
| `S` | Logged in, vault exists (state `SETUP` or `ACTIVE`), may be locked |
| `V` | Vault open in this browser |
| `V+F` | Vault open and a passed fresh check for exactly this action |
| `CE` | Logged in with role `corpus-editor` |
| `OP` | Logged in with role `operator` |

An ID of another user always gives 404 `not_found`.

### 8.1 Login, account, vault (part 01)

| Method and path | Purpose | State |
|---|---|---|
| GET `/api/public-config` | App name, limits, languages, version | A |
| GET `/api/me` | Login state, roles, language, app state (9.1), remaining session times. Never extends a session | A |
| GET `/api/auth/login` | Start the login. `ui_locales=de` or `ui_locales=en` gives Keycloak the language of the app. `?prompt=login` asks Keycloak for a fresh login and ends an old login at the app first; refused when `Sec-Fetch-Site` is `cross-site` | A |
| GET `/api/auth/callback` | Return from Keycloak | A |
| GET `/api/auth/logout` | End the login and all vault sessions of this login. With the fresh login, the only GET with an effect; refused when `Sec-Fetch-Site` is `cross-site` | A |
| POST `/api/auth/backchannel-logout` | Signed logout message from Keycloak. No CSRF header; the token signature is checked | A |
| GET `/api/account` | Settings and account state | L |
| PATCH `/api/account` | Change language or monthly AI limit | L |
| POST `/api/account/deletion` | Delete the account. With a fresh check: at once. With only a fresh Keycloak login: after the waiting time | L, or V+F to delete at once |
| DELETE `/api/account/deletion` | Cancel a deletion that still waits | L |
| POST `/api/vault` | Create the vault in state `SETUP`. Field `restart`: first delete the own vault that is still in `SETUP` | L |
| GET `/api/vault` | State, unlock methods, key change state. Labels, the name and the persons only if the vault is open | S |
| PATCH `/api/vault` | Vault name, persons of the household | V |
| POST `/api/vault/checks` | Start a check for one purpose (9.4). Returns the IDs that the browser needs to make the unlock key | S |
| PUT `/api/vault/checks/{checkId}/unlock-key` | Raw, 32 bytes. Opens the vault key. Purpose `UNLOCK` creates the vault session | S |
| POST `/api/vault/methods` | Store a new vault code or recovery key in state `UNTESTED`. Field `replaces`: the method that it replaces | S (`SETUP`, but V+F to remove an `ENROLLED` method), else V+F |
| PATCH `/api/vault/methods/{methodId}` | Change the label | V |
| POST `/api/vault/key-change` | "Lost or stolen": new keys and new encryption of all data. From the gate step | V+F |
| GET `/api/vault/key-change` | Progress | V |
| POST `/api/vault/lock` | `scope`: `THIS` or `ALL` | L |
| POST `/api/vault/activity` | "Stay open": extends the idle time | V |
| GET `/api/vault/sessions` | List of vault sessions | L |
| DELETE `/api/vault/sessions/{sessionId}` | End one session | L |

### 8.2 Uploads, documents, search, export (part 05)

| Method and path | Purpose | State |
|---|---|---|
| POST `/api/uploads` | Announce one file: name, size, type. Checks the limits | V |
| PUT `/api/uploads/{uploadId}/content` | Raw stream of the file, once | V |
| GET `/api/uploads` | Uploads that are not finished, with state and reason | V |
| GET `/api/uploads/{uploadId}` | One upload with its documents and jobs | V |
| POST `/api/uploads/{uploadId}/read` | Start or repeat reading | V |
| DELETE `/api/uploads/{uploadId}` | Delete the upload and all its documents. The query says what the person saw: `version` and `documents`. `confirm=frozen` if a frozen return uses one of them | V |
| GET `/api/uploads/{uploadId}/split-plan` | Proposed split | V |
| POST `/api/uploads/{uploadId}/split-plan/decision` | Approve (with changed page ranges) or reject | V |
| POST `/api/documents/query` | Document list: filter, sort, paging. All filters in the body | V |
| GET `/api/documents/{documentId}` | One document | V |
| PATCH `/api/documents/{documentId}` | Change name, type, year, person, issuer | V |
| DELETE `/api/documents/{documentId}` | Delete. The query says what the person saw: `version` and `last`. `confirm=frozen` if a frozen return uses it | V |
| GET `/api/documents/{documentId}/content` | Raw original file of the upload | V |
| GET `/api/documents/{documentId}/pages/{page}/image` | Raw page image | V |
| GET `/api/documents/{documentId}/pages/{page}/text` | Text and places | V |
| GET `/api/documents/{documentId}/values` | Newest value set | V |
| POST `/api/documents/{documentId}/values` | Add a value by hand | V |
| PUT `/api/documents/{documentId}/values/{valueId}` | Confirm, correct or dismiss a value | V |
| GET `/api/documents/{documentId}/values/{valueId}/history` | All versions of a value | V |
| POST `/api/documents/{documentId}/extraction` | Read the values again with AI | V |
| POST `/api/documents/{documentId}/duplicate-decision` | "Same paper" or "not a duplicate" | V |
| POST `/api/search` | Full-text search with hits on the page | V |
| POST `/api/exports` | Plan an export: list of parts | V+F |
| GET `/api/exports/{exportId}` | Is the list still good, and does a part run? Starts nothing | V |
| GET `/api/exports/{exportId}/parts/{part}` | Raw ZIP stream of one part | V |

### 8.3 Jobs and changes (part 04, polling part 03)

| Method and path | Purpose | State |
|---|---|---|
| GET `/api/jobs` | Own jobs: type, state, failure code, times | L |
| GET `/api/jobs/{jobId}` | One job | L |
| POST `/api/jobs/{jobId}/cancel` | Cancel | L |
| POST `/api/jobs/{jobId}/retry` | New job with the same work | V |
| POST `/api/jobs/cancel-all` | "Stop jobs" | L |
| GET `/api/changes?after={cursor}` | IDs that changed (section 12) | L |

### 8.4 AI and analyst (part 06)

| Method and path | Purpose | State |
|---|---|---|
| GET `/api/ai/providers` | Providers, models, country, retention, consent text version | L |
| GET `/api/ai/use` | Tokens, cost, reserved cost and limit of this month | L |
| GET `/api/consents` | All consents | L |
| POST `/api/consents` | Give a consent for one provider and one purpose | V+F |
| DELETE `/api/consents/{consentId}` | Take a consent back. The row stays | L |
| POST `/api/agent/runs/preview` | Question in, proposed documents, provider, country and max cost out | V |
| POST `/api/agent/runs` | Start a question or a year analysis with the approved documents. Needs an active consent `ANALYST` | V |
| GET `/api/agent/runs` | List of runs | V |
| GET `/api/agent/runs/{runId}` | Answer with citations | V |
| DELETE `/api/agent/runs/{runId}` | Delete a run | V |
| GET `/api/agent/runs/{runId}/proposals` | Proposals of a run | V |
| POST `/api/proposals/{proposalId}/decision` | Accept or reject | V |
| GET `/api/open-questions` | List | V |
| POST `/api/open-questions` | Add a question | V |
| PATCH `/api/open-questions/{questionId}` | Add a fact, close or open again. History stays | V |
| GET `/api/corpus/sources` | Approved sources | L |
| GET `/api/corpus/versions/{versionId}` | One source version | L |
| GET `/api/corpus/versions/{versionId}/content` | Raw official file | L |
| GET `/api/corpus/versions/{versionId}/pages/{page}/text` | Text of a page, for a citation | L |

### 8.5 Periods and returns (part 07 content, part 03 bodies)

| Method and path | Purpose | State |
|---|---|---|
| GET `/api/periods` | Years of the vault | V |
| POST `/api/periods` | Add a year | V |
| GET `/api/periods/{periodId}` | One year with state and counts | V |
| DELETE `/api/periods/{periodId}` | Delete the year with its documents. `?confirm=frozen` if needed | V |
| GET `/api/periods/{periodId}/checklist` | What is here, what is missing | V |
| PATCH `/api/periods/{periodId}/checklist` | Mark an item "not needed" or take the mark back | V |
| GET `/api/periods/{periodId}/overview` | Totals from checked values, open items | V |
| POST `/api/periods/compare` | Key values over several years (FR-88, S) | V |
| POST `/api/periods/{periodId}/filing` | Create the return | V |
| GET `/api/filings/{filingId}` | State and own entries | V |
| PATCH `/api/filings/{filingId}` | Own entries: field, value, note | V |
| GET `/api/filings/{filingId}/guide` | Fill guide: fields, values, calculation, sources | V |
| GET `/api/filings/{filingId}/attachments` | List of papers for the canton | V |
| POST `/api/filings/{filingId}/freeze` | Make the frozen copy, with filing date and receipt document | V |
| GET `/api/frozen-filings/{frozenFilingId}` | Frozen copy | V |
| DELETE `/api/frozen-filings/{frozenFilingId}` | Delete the frozen copy | V |

### 8.6 Access log and administration

| Method and path | Purpose | State | Part |
|---|---|---|---|
| GET `/api/access-log` | Own access log, newest first | L | 02 |
| GET `/api/admin/corpus/sources` | All sources with all versions | CE | 06 |
| POST `/api/admin/corpus/sources` | Add a source | CE | 06 |
| POST `/api/admin/corpus/sources/{sourceId}/versions` | Announce a new version with the fields of FR-51 | CE | 06 |
| PUT `/api/admin/corpus/versions/{versionId}/content` | Raw official file, or the text file that `docproc corpus-text` made of it. The media type tells which | CE | 06 |
| GET `/api/admin/corpus/versions/{versionId}/comparison` | Difference to the last approved version | CE | 06 |
| POST `/api/admin/corpus/versions/{versionId}/approve` | Approve, sign, make a new release | CE | 06 |
| POST `/api/admin/corpus/versions/{versionId}/withdraw` | Withdraw, make a new release | CE | 06 |
| GET `/api/admin/ops/jobs` | Job counts by type, state and failure code; list without content | OP | 09 |
| GET `/api/admin/ops/users` | Cost and storage size per user ID | OP | 09 |
| GET `/api/admin/ops/system` | Runners, signature age, backup age, open vault count | OP | 09 |

### 8.7 Internal paths (part 04). Never reachable through `web`

They listen on a second port of `vault-service` (section 13.3). The public port refuses them, and the internal port refuses `/api`.

| Method and path | Caller | Login | Purpose |
|---|---|---|---|
| POST `/internal/jobs/claim` | runner | Keycloak client credentials, role `sandbox-runner` | Take the next job: IDs, type, attempt, limits, job token. 204 if there is none |
| POST `/internal/jobs/{jobId}/attempts/{attempt}/heartbeat` | runner | same | Renew the lease. The answer says continue or stop |
| POST `/internal/jobs/{jobId}/attempts/{attempt}/end` | runner | same | End code, times, token counts of the gateway |
| POST `/internal/runners/heartbeat` | runner | same | Sign of life, version, signature age, units that are alive |
| POST `/job/v1/key` | sandbox through gateway | job token, added by the gateway; from the gate step also the pod token | Public key in, sealed packet out. Works once per attempt |
| GET `/job/v1/inputs/{number}` | same | same token, after the packet was given | Raw locked input: file, page set, corpus release |
| PUT `/job/v1/outputs/{number}` | same | same | Raw locked output part, for example a page image |
| POST `/job/v1/result` | same | same | Locked result with the list of outputs. Accepted once |
| POST `/ai/v1/chat/completions` | sandbox B to its gateway | none; the gateway belongs to one unit | AI request. This path exists only in the gateway |

The sandbox may send `/job/v1/key` again with the **same** public key after a lost answer, while the vault is open. The packet is never stored.

### 8.8 Common rules

- Paging: `offset` and `limit` in the query (GET) or body (query paths). Answer: `{"items": [], "total": 0, "offset": 0, "limit": 50}`.
- Versioned records send `version`. PATCH, PUT and decision requests send back the `version` that the user saw. A difference gives 409 `version_conflict`.
- Create requests need `Idempotency-Key`. The same key with the same body gives the first answer again.
- GET changes no record and no session state, except the logout and the fresh login (`/api/auth/login?prompt=login`, which ends an old login at the app). Another site cannot start these two. Three side effects are permitted: a line in the access log, a longer idle time if the request has `X-Docvault-Activity: user`, and the end of a vault session whose cookie comes with another login (01, section 10.4). Another site cannot send this header, and it cannot change a cookie.

---

## 9. States

### 9.1 App state (field `appState` in `/api/me`)

| State | Meaning | Next |
|---|---|---|
| `ANONYMOUS` | No login | `NO_VAULT`, `SETUP`, `LOCKED`, `OPEN`, `CLOSING` |
| `NO_VAULT` | Logged in, first run not started | `SETUP` |
| `SETUP` | Vault exists, fewer than two tested methods, no data possible | `OPEN` |
| `LOCKED` | Vault is ready, not open in this browser | `OPEN` |
| `OPEN` | Vault is open in this browser | `LOCKED` |
| `CLOSING` | Account deletion is planned or runs | Cancelled: `LOCKED`, `SETUP` or `NO_VAULT`, as before. Else the end |

Stored: `vault.state` = `SETUP`, `ACTIVE`, `CLOSING`. `app_user.state` = `ACTIVE`, `CLOSING`. `appState` is calculated.

### 9.2 Vault session

| State | Session row | Key in memory | How it changes |
|---|---|---|---|
| `OPEN` | valid | yes | Unlock |
| `DORMANT` | valid | no | After a restart. The next request with the cookie opens the vault again and gives `OPEN` |
| `ENDED` | deleted | no (dropped within 5 s, T) | See the reasons |

End reasons (fixed list, also in the access log): `IDLE`, `TOTAL`, `USER_LOCK`, `USER_LOCK_ALL`, `USER_ENDED_SESSION`, `LOGOUT`, `LOGIN_CHANGED`, `METHOD_REMOVED`, `ACCOUNT_CLOSING`, `UNLOCK_FAILED`.

The open vault leaves the memory when its last session ends. Jobs without a packet then go to `WAITING_UNLOCK`.

### 9.3 Unlock method and key change

| Record | States |
|---|---|
| `unlock_method.kind` | `VAULT_CODE`, `RECOVERY_KEY` |
| `unlock_method.state` | `UNTESTED` -> `ENROLLED` (vault key sealed to it) -> `ACTIVE` (a second check opened the vault key). A replaced method has no row |
| `key_change.kind` | `RELOCK` (new vault key, same data keys), `REENCRYPT` ("lost or stolen") |
| `key_change.state` | `KEY_CHANGED` -> `RELOCKING` -> `REENCRYPTING` (only `REENCRYPT`) -> `DONE` |

### 9.4 Unlock check

Purposes: `UNLOCK`, `ENROL_METHOD`, `TEST_METHOD`, and the actions that need a fresh check: `REPLACE_VAULT_CODE`, `REPLACE_RECOVERY_KEY`, `LOST_METHOD`, `EXPORT`, `GIVE_CONSENT`, `DELETE_ACCOUNT`, `INVITE_MEMBER` (later).

States: `STARTED` -> `PASSED` -> `USED`. End: `FAILED`, `EXPIRED`. For each purpose and for both kinds, the unlock key must open the vault key. Only the first `ENROL_METHOD` of a method has nothing to open yet. A check belongs to one `sub`, one login and one purpose, and is used once.

How a new method becomes `ACTIVE` (FR-17): `POST /api/vault/methods` stores it as `UNTESTED` without a public key. A check `ENROL_METHOD` brings the unlock key; the server makes the key pair, stores the public key and seals the vault key to it (`ENROLLED`). A second check `TEST_METHOD` must open the vault key (`ACTIVE`). In `SETUP`, the first passed `ENROL_METHOD` also makes the vault key (epoch 1) and starts a vault session, so that the second method can be enrolled. The vault becomes `ACTIVE` when the vault code and the recovery key are `ACTIVE`. Until then, all paths for uploads and documents answer `vault_setup_incomplete`.

A replacement works the same way for both kinds: the new row goes from `UNTESTED` to `ENROLLED` to `ACTIVE`, and the old method works until then. The passed test removes the old row and starts a key change `RELOCK`, in one transaction.

### 9.5 Upload and document

`upload.readingState` (locked content):

| State | Meaning |
|---|---|
| `RECEIVING` | Announced, content not complete. Deleted after 1 hour |
| `STORED` | Original is locked and stored. No reading started |
| `READING` | At least one job of the upload is not finished |
| `SPLIT_REVIEW` | The split waits for the user |
| `READ` | Text is there. Values if a consent exists |
| `FAILED` | A job failed for good, or its reading was stopped. The original stays, "read again" is possible |
| `BLOCKED` | Virus found. Only delete is possible |

`document.reviewState` is calculated: `NO_VALUES`, `TO_CHECK`, `CHECKED`.

### 9.6 Value

`value.state`, the four marks of FR-27:

| State | Text in the UI (key) | Set by |
|---|---|---|
| `MACHINE` | "read by machine" (`value.machine`) | Intake of `EXTRACT` or `STATEMENT_IMPORT` |
| `UNCLEAR` | "unclear" (`value.unclear`) | Intake: low confidence, a wrong sign in a number, no place found, an unsure page (part 05, section 6.4), or two readings differ |
| `CALCULATED` | "calculated" (`value.calculated`) | Code, from other values. Needs the check state of its inputs |
| `CHECKED` | "checked by a person" (`value.checked`) | A person confirmed, corrected or added the value |

Rules: `MACHINE` or `UNCLEAR` -> `CHECKED` only by a person. A new reading never changes a `CHECKED` value; it adds a hint "differs". A correction keeps the machine value in the history and sets `corrected: true`. `dismissed: true` hides a wrong value; it is not used anywhere. A `CALCULATED` value counts as checked only if all its inputs are `CHECKED`.

### 9.7 Agent run, proposal, open question

| Record | States |
|---|---|
| Agent run (calculated from the job and the checker) | `WAITING`, `RUNNING`, `RESULT_WAITING`, `ANSWERED`, `UNKNOWN` ("I do not know"), `REFUSED` (checker blocked the answer), `FAILED`, `CANCELLED` |
| Statement type in an answer | `RULE` (a tax rule, for the tax pack), `AMOUNT`, `EXPLANATION`, `UNKNOWN` |
| Proposal | `OPEN`, `ACCEPTED`, `REJECTED`, `OUTDATED` (the target changed) |
| Open question | `OPEN`, `CLOSED` |

### 9.8 Period, return, corpus, consent

| Record | States |
|---|---|
| Checklist item | `PRESENT`, `MISSING`, `TO_CHECK`, `NOT_NEEDED` |
| Return (`filing`) | `DRAFT`, `READY` (all used fields are ready), `FROZEN` (a frozen copy exists and nothing changed since) |
| Guide field | `EMPTY`, `NEEDS_CHECK`, `READY`, `IMPORT_IN_FORM` (FR-89), `NOT_SUPPORTED` |
| Source version | `DRAFT`, `APPROVED`, `REPLACED`, `WITHDRAWN` |
| Consent | `ACTIVE`, `WITHDRAWN`, `OUTDATED` (provider, country, retention or text changed) |
| Consent purpose | `READ_UPLOADS` (split and values of uploads), `ANALYST` (questions and year analysis). Both last until they are taken back. Each agent run also needs its own approval of the documents (FR-64); this approval is stored in the agent run |
| Deletion task | `PLANNED`, `RUNNING`, `DONE`, `CANCELLED` |

### 9.9 Other fixed words

| Record or field | Words |
|---|---|
| Stored object, state | `WRITING`, `STORED`, `DELETE_PENDING` |
| Stored object, kind | `UPLOAD_FILE`, `PAGE_TEXT`, `PAGE_IMAGE`, `INDEX_FILE`, `RESULT`, `RESULT_PART` |
| Deletion task, target type | `ACCOUNT`, `PERIOD`, `UPLOAD`, `DOCUMENT`, `AGENT_RUN`, `FROZEN_FILING`, `UNLOCK_METHOD` |
| Deletion task, step | `NEW`, `LOCKED_OUT`, `KEYS`, `OBJECTS`, `ROWS`, `LOGIN`, `LISTED` |
| Split decision | `APPROVED`, `REJECTED` |
| Proposal decision | `ACCEPTED`, `REJECTED` |
| Duplicate decision | `SAME`, `DIFFERENT` |
| Proposal kind | `VALUE_CORRECT`, `VALUE_ADD`, `DOCUMENT_CHANGE`, `CHECKLIST_NOT_NEEDED`, `OWN_ENTRY`, `OPEN_QUESTION` |
| Role of a person in the household | `PRIMARY`, `PARTNER`, `CHILD`, `OTHER` |

---

## 10. Jobs

### 10.1 Job types

| Type | Sandbox | Input | Output | AI | Prio |
|---|---|---|---|---|---|
| `SCAN` | A | One upload | Virus result, real file type, page count, pages with a text layer | no | M |
| `OCR` | A | One upload, page range of max 40 pages | One page set: text, places, page images | no | M |
| `STATEMENT_IMPORT` | A | One upload that has a machine-readable bank tax statement | Values, or "not possible" | no | S |
| `SPLIT` | B | Text of all pages of one upload | Proposed page ranges with document types | one call | M |
| `EXTRACT` | B | Text (or page images) of one document, field list from the pack | Values with places, type, year, person, issuer | one call | M |
| `QUESTION` | B | Question, text of approved documents, corpus release | Statements, proposals | loop | M |
| `YEAR_ANALYSIS` | B | Findings from code, values of two years, text of approved documents, corpus release | Statements, proposals | loop | M |

Order for one upload:

1. Stored upload -> `SCAN`.
2. Intake of `SCAN` -> one `OCR` job per 40 pages (and `STATEMENT_IMPORT` if barcode pages of a bank statement were found in a PDF).
3. Intake of the last `OCR` -> `SPLIT`, if the upload has more than one page and an active consent `READ_UPLOADS`. Else `EXTRACT`, if a consent exists. Else the upload is `READ`, and the user adds values by hand.
4. Decision on the split -> one `EXTRACT` per document. If `SPLIT` finds only one document, there is no split plan and `EXTRACT` follows at once.

"One call" means one AI call, and at most one repair call after a broken answer.

Each next job is made in the intake, so only while the vault is open.

### 10.2 Job states

| State | Meaning |
|---|---|
| `WAITING_UNLOCK` | Needs an open vault |
| `QUEUED` | Vault is open. A runner may take it |
| `STARTING` | A runner took it. The sandbox has no packet yet |
| `RUNNING` | The packet was given to the sandbox |
| `RESULT_STORED` | A locked result waits for the intake |
| `DONE` | Intake finished |
| `FAILED` | Final error with a failure code |
| `CANCELLED` | Stopped by the user, by a deletion, by a withdrawn consent, by a key change of kind `REENCRYPT`, or because another job of the upload found a virus |

| From | To | Event |
|---|---|---|
| (new) | `QUEUED` | Created. Jobs are created only while the vault is open |
| `QUEUED` | `STARTING` | Claim. Checks: vault open, consent, cost reserved. `attempt` + 1 |
| `QUEUED` | `WAITING_UNLOCK` | Vault locked |
| `QUEUED` | `FAILED` | `consent_missing`, `ai_limit_reached` |
| `WAITING_UNLOCK` | `QUEUED` | Vault opened |
| `STARTING` | `RUNNING` | `/job/v1/key` answered with the packet |
| `STARTING` | `WAITING_UNLOCK` | Vault locked before the packet. Not counted as a try |
| `STARTING`, `RUNNING` | `QUEUED` or `WAITING_UNLOCK` | Technical error or lost lease, tries left. `tries` + 1, pause before the next claim |
| `STARTING`, `RUNNING` | `WAITING_UNLOCK` | Restore of a backup (part 09, section 21). Not counted as a try |
| `STARTING`, `RUNNING` | `FAILED` | Final error, or no tries left |
| `RUNNING` | `RESULT_STORED` | `/job/v1/result` accepted. The vault may be locked |
| `RESULT_STORED` | `DONE` | Intake, now or at the next unlock |
| `RESULT_STORED` | `FAILED` | `result_invalid`, `vault_full` |
| every state except the last three | `CANCELLED` | Cancel. The runner gets "stop" at the next heartbeat and destroys the unit |

Rules:

- Every write to a job names `attempt`. A write with an old number changes nothing and gives 409 `attempt_outdated`.
- The answer of the checker does not change the job state. A refused answer is a `DONE` job and an agent run `REFUSED`.
- **D14 is open.** The base rule is the table above. If the owner says "yes", only two rules change: jobs of an import whose data keys the service still holds may stay `QUEUED` after a lock, and the follow-up jobs of 10.1 must be possible without the vault key. The configuration key `docvault.jobs.finish-import-after-lock` is reserved and `false`. Part 04 describes the "yes" design in one short section, marked "not decided".

### 10.3 Failure codes of jobs

| Code | Try again automatically | Meaning for the user |
|---|---|---|
| `virus_found` | no | The file has a virus |
| `signatures_too_old` | yes | The virus scan is not ready |
| `file_type_refused` | no | Not a PDF, JPEG or PNG |
| `file_has_password` | no | The PDF, or a file inside it, has a password or is locked against changes |
| `file_damaged` | no | The file cannot be read |
| `too_many_pages` | no | More pages than the limit |
| `page_too_large` | no | A page is too large |
| `vault_full` | no | The vault has too many pages (L16). Set by the intake of `SCAN` |
| `ocr_failed` | yes | Text reading failed |
| `statement_invalid` | no | The bank statement data is not complete; OCR is used |
| `consent_missing` | no | No consent for the provider |
| `ai_limit_reached` | no | The monthly limit is reached |
| `job_budget_reached` | no | The work was larger than its budget |
| `ai_provider_unavailable` | yes | The AI provider does not answer |
| `ai_request_refused` | no | The gateway or the provider refused the request |
| `answer_invalid` | yes | The AI answer had a wrong format |
| `answer_truncated` | no | The AI answer was cut |
| `agent_step_limit` | no | Too many steps |
| `sandbox_start_failed` | yes | Technical error |
| `sandbox_lost` | yes | Technical error |
| `sandbox_memory` | yes | Technical error |
| `job_timeout` | yes | The work took too long |
| `isolation_not_proven` | no, alarm | Technical error |
| `second_key_refused` | no, alarm | Technical error |
| `packet_invalid` | yes | Technical error |
| `result_invalid` | no | Technical error |
| `internal_error` | yes | Technical error |

An upload (part 05, section 3.6) can also have a problem that is no failure:

| Problem of an upload | Meaning for the user |
|---|---|
| `cancelled` | The reading was stopped, by the person or by a key change of kind `REENCRYPT`. The text names nobody, because the code does not say who it was |

End codes of an attempt: `ok`, `vault_locked`, `cancelled`, or a failure code.

### 10.4 Work inside `vault-service` (no sandbox, no job row)

| Name | When | Job |
|---|---|---|
| `SessionSweep` | every 30 s | Delete ended sessions and checks, drop open vaults |
| `LeaseSweep` | every 30 s | Find lost leases |
| `IntakeRun` | at unlock and after each result, one per vault at a time | Result intake |
| `KeyChangeRun` | while the vault is open | Relock or re-encrypt in batches |
| `IndexSave` | after changes, max every 60 s (T), and at lock | Write the locked index snapshot |
| `DeletionRun` | every 60 s, and at once after a person deleted a document or an upload | Next steps of deletion tasks |
| `ObjectPurge` | at the start, then daily; failed writes every 60 s | Delete old S3 objects and old files of the delete list. Count the S3 objects without a row |
| `DeleteListWatch` | 1 hour after the start, then daily. After a fault of S3 again after 1 hour | Look for entries of the delete list whose target lives (02, section 14.3). It only raises an alarm |
| `AccountsScopeWatch` | at the start, then daily, only with the flag `account-deletion` | Look if the client that deletes a login has the scope for it (09, section 11.1) |
| `JobPurge`, `IdempotencyPurge` | at the start, then daily | Delete old rows |
| `FormatUpgrade` | while the vault is open | Write old format versions again in the newest one (NFR-56). Not in the MVP |

Outside `vault-service`: the clean-up job for the access log, the backup job and the ClamAV signature job (part 09).

---

## 11. Errors

### 11.1 Format

All errors under `/api`, `/internal` and `/job` use `application/problem+json` (RFC 9457):

```json
{
  "type": "about:blank",
  "status": 409,
  "code": "version_conflict",
  "requestId": "00000000-0000-4000-8000-000000000000",
  "fields": [{ "name": "limit", "code": "too_large" }]
}
```

- `code` is from the list below. The UI translates it with the key `error.<code>`.
- There is no `title` or `detail`. The server never sends a sentence, a refused value, an exception text or an ID of another user.
- `fields` only with `invalid_field`. Field codes: `required`, `too_long`, `too_large`, `too_small`, `wrong_format`, `not_allowed`.
- Java: domain code throws `Refusal(code)`. One mapper makes the answer. All else is `internal_error` with only the request ID.
- An unknown code in the UI shows the general error text with the request ID.

### 11.2 Codes of `/api`

| Status | Code | Meaning |
|---|---|---|
| 400 | `malformed_request` | Not readable |
| 400 | `invalid_field` | See `fields` |
| 401 or 499 | `login_required` | No valid login. 499 comes from Quarkus for script requests and can have an empty body |
| 403 | `role_missing` | The role is missing |
| 403 | `origin_refused` | CSRF header, Origin or Sec-Fetch-Site is wrong |
| 403 | `fresh_check_required` | No passed, unused check for this action |
| 403 | `fresh_login_required` | The Keycloak login is too old for this action, or the person did not type the password for it |
| 403 | `consent_required` | No active consent for this provider and purpose |
| 404 | `not_found` | Does not exist, or belongs to another user |
| 405 | `method_not_allowed` | |
| 409 | `version_conflict` | The record changed since the user read it |
| 409 | `state_conflict` | Not possible in the state of this record |
| 409 | `idempotency_conflict` | Same key, other body |
| 409 | `other_login` | The request names another login than the one that sends it, or none |
| 409 | `vault_exists` | The user has a vault |
| 409 | `vault_setup_incomplete` | First run is not finished |
| 409 | `method_list_damaged` | The check value of the method list is wrong. Alarm |
| 409 | `key_change_running` | Wait for the key change |
| 409 | `key_change_stopped` | A key change cannot start or go on. The operator must look |
| 409 | `old_key_missing` | The vault key for this record is gone, so nobody may write over it |
| 409 | `vault_content_damaged` | The content of the vault row does not open, so no key change starts |
| 409 | `used_in_frozen_return` | Needs `confirm=frozen` |
| 409 | `values_not_checked` | A value is not checked (FR-81) |
| 409 | `consent_outdated` | The consent text or the provider data changed |
| 409 | `account_closing` | The account is being deleted |
| 410 | `check_expired` | The unlock check is too old |
| 413 | `file_too_large` | |
| 415 | `media_type_refused` | Wrong content type of the request |
| 422 | `unlock_failed` | The unlock key does not open the vault key |
| 422 | `method_test_failed` | The new method did not open the vault key |
| 422 | `file_type_refused` | The first bytes are not PDF, JPEG or PNG |
| 422 | `size_mismatch` | The stream has another size than announced |
| 422 | `too_many_files` | Upload limit |
| 422 | `vault_full` | Size or document limit of the vault |
| 422 | `too_many_documents` | More documents than an agent run allows |
| 422 | `year_not_supported` | The pack has no return for this year, does not take this year at all, or is not enabled |
| 423 | `vault_locked` | The vault is not open in this browser. The UI shows the unlock page, never the login. Only after the activity call it asks `/api/me` first (part 08, section 4) |
| 429 | `too_many_requests` | With `Retry-After` |
| 429 | `ai_limit_reached` | Monthly AI limit |
| 500 | `internal_error` | |
| 503 | `vault_capacity_reached` | No memory for one more open vault |
| 503 | `service_unavailable` | Database or storage is down. With `Retry-After` |
| 503 | `login_service_unavailable` | Keycloak is down |

### 11.3 Codes of `/internal`, `/job` and the gateway

| Status | Code | From |
|---|---|---|
| 401 | `job_token_invalid` | `/job` |
| 403 | `pod_proof_invalid` | `/job` |
| 409 | `second_key_refused` | `/job/v1/key` with another public key. Stops the job |
| 409 | `result_exists` | `/job/v1/result` a second time |
| 409 | `attempt_outdated` | `/internal`, `/job` |
| 423 | `vault_locked` | `/job/v1/key` |
| 404 | `route_refused` | Gateway: path, method or query is not permitted |
| 413 | `ai_request_too_large` | Gateway |
| 422 | `ai_field_refused` | Gateway: unknown field, URL source, provider tool |
| 422 | `ai_model_refused` | Gateway: other model or output cap too high |
| 429 | `job_budget_reached` | Gateway |
| 502 | `ai_provider_error` | Gateway |
| 504 | `ai_provider_timeout` | Gateway |

---

## 12. Changes and polling

There are no WebSockets and no server-sent events in the MVP. The browser polls one path.

```http
GET /api/changes?after=00000000-0000-4000-8000-000000000000-0
```

```json
{
  "cursor": "00000000-0000-4000-8000-000000000000-1",
  "reset": false,
  "appState": "OPEN",
  "idleEndsAt": "1970-01-01T00:15:00Z",
  "totalEndsAt": "1970-01-01T01:00:00Z",
  "items": [
    { "kind": "job", "id": "00000000-0000-4000-8000-000000000001", "version": 1 }
  ]
}
```

- An item says only that a record changed. It holds no content. `id` is the ID of the record. For `value_set` it is the ID of the document, because no answer names the ID of a value set. The browser then reads the record again.
- `kind`: `vault`, `unlock_method`, `vault_session`, `key_change`, `upload`, `document`, `value_set`, `split_plan`, `job`, `agent_run`, `proposal`, `open_question`, `period`, `filing`, `frozen_filing`, `consent`, `ai_use`, `account`.
- `idleEndsAt` and `totalEndsAt` are there only while this browser has a vault session, also in `SETUP`.
- The feed is in the memory of `vault-service`: the last 1,000 changed records per user (L67) and 20,000 of all users (L68). It goes away when no browser of the user asked for one hour (L69). A cursor is an opaque text. If it is not known (first request, restart, too old, of another user), the answer has `reset: true` and the browser reads all its data again.
- There is one feed because there is one instance (TD3). With a second one, a browser would not hear the changes that the other one made.
- Interval (T): 3 seconds while a job of the user is active, else 15 seconds. No polling in a hidden tab; one request when the tab becomes visible. After an error: pause doubles up to 60 seconds, with a random part.
- **Polling never extends the idle time.** Only requests with `X-Docvault-Activity: user` do, and never more than the total time.
- When `appState` is not `OPEN`, or a request gets `vault_locked` (for the activity call: part 08, section 4), the browser clears all opened data at once and tells other tabs (`BroadcastChannel` name `docvault`).

---

## 13. Configuration

### 13.1 Prefix and rules

Prefix of all own keys: `docvault.` in YAML, `DOCVAULT_` in the environment (`docvault.session.idle` = `DOCVAULT_SESSION_IDLE`). Quarkus keys keep their names. The gateway, the probe and the sandboxes read only environment variables.

- A secret or an address has no default: without it, the service does not start. Only limits have defaults (section 14).
- A secret comes from a mounted file or an environment variable, never from the repository.
- No switch turns off the login, the CSRF rule, row-level security, encryption or the virus scan.

### 13.2 Groups

| Group | Content | Part |
|---|---|---|
| `docvault.brand.name` | Product name in the UI and on the login pages | 08, 09 |
| `docvault.public-origin` | Origin of the app | 01 |
| `docvault.session.*`, `docvault.checks.*` | Times of sessions and checks. `session.login-max`: longest Keycloak login | 01 |
| `docvault.key-change.*` | Batch size. `reencrypt-enabled`: "lost or stolen", `false` until the gate step | 01 |
| `docvault.features.*` | Switches for pages that are not finished. Never for a security rule | 09 |
| `docvault.release.*` | `version-file`: path of the mounted file with the version. `default-text`: the answer without a file (`local`). `read-every`: 10 s (T) | 11 |
| `docvault.build.commit` | Full commit ID, set by the build of the image. Only for the start log | 11 |
| `docvault.db.app.*`, `docvault.db.worker.*` | Two connection pools: `url`, `ca` and `password-file`. No default | 02 |
| `docvault.db.migrate.*` | Address, CA and password file. Only for the command `migrate`, never for the running service | 02 |
| `docvault.login.*` | The login with Keycloak: `url` of the realm, `ca` and `secret-file` of the client `docvault-web`. No default | 01 |
| `docvault.accounts.*` | The deletion of a login at Keycloak: `secret-file` of the client `docvault-accounts`. The address and the CA are those of `docvault.login.*`. No default | 09 |
| `docvault.storage.*` | The live S3 storage: `endpoint`, `region`, `key-id`, `secret-file` (path of the file with the secret half of the key), `buckets.vault`, `buckets.control`. No default. `ca`: optional | 02, 05 |
| `docvault.retention.*` | Retention times | 02 |
| `docvault.web.*` | Paging, idempotency, polling | 03 |
| `docvault.jobs.*` | Internal port, lease, tries, pauses, parallel jobs | 04 |
| `docvault.runner.*` | Arm (`docker` or `kubernetes`), images by digest, namespace, runtime class, resources | 04 |
| `docvault.gateway.*` | AI address, path, key, body and token limits | 04 |
| `docvault.upload.*`, `docvault.index.*`, `docvault.export.*` | Limits of files, index and export | 05 |
| `docvault.ai.*` | Providers, models, prices with source and date, default provider (empty until D3), `job-budget.*` per job type, `call-timeout` | 06 |
| `docvault.corpus.*` | `signing-key`: path of the PEM file with the key pair. No default. `old-public-keys`: paths of the old public keys, optional | 06 |
| `docvault.packs.enabled` | List of pack IDs. MVP: `ch-zh-tax`. Required as soon as the image holds a pack (09, section 13) | 07 |
| `docvault.log.*`, `docvault.metrics.*` | Logs and metrics | 09 |
| `docvault.tls.*` | Paths of the PEM files `certificate` and `key` of the service. No default | 09 |

### 13.3 Ports and local names

| Service | Port | Use |
|---|---|---|
| `web` | 8443 | The only public port, TLS |
| `vault-service` | 8443 | `/api`, TLS, reached only by `web` |
| `vault-service` | 8444 | `/internal`, `/job`, TLS, reached only by runner and gateways. A second Vert.x HTTPS server inside the same service (04, section 6) |
| all Java services | 9000 | Health and metrics, never public |
| gateway | 8443 | Only inside its unit, TLS with a certificate per unit |

Local Docker: app `https://app.localhost:8443`, Keycloak `https://id.localhost:8444`. All ports bind to `127.0.0.1`. If password apps fill in the vault code on `app.localhost`: not verified, the test by hand of spike 1 is open ([record](../spikes/spike-1-vault-code.md)); fallback is `localhost`.

---

## 14. Limits

All values are defaults, and all are targets (T), except L66 and L82, which were measured on a GitHub machine and not on the target host. The service does not start when L18 is shorter than two times the longest write to S3 (part 09, section 13, check 18). "Checked by" names the place that refuses; the UI also shows the limit.

| No. | Limit | Value | Key `docvault.` | Checked by |
|---|---|---|---|---|
| L01 | Idle time of a vault session | 15 min | `session.idle` | `vault-service` |
| L02 | Total time of a vault session | 60 min | `session.total` | `vault-service` |
| L03 | Warning in the UI before a lock | 2 min | `session.warning` | UI |
| L04 | Memory dropped after a lock | 5 s | - | `vault-service` |
| L05 | Life of an unlock check | 2 min | `checks.ttl` | `vault-service` |
| L06 | Age of the Keycloak login for an account deletion without unlock | 5 min | `checks.fresh-login` | `vault-service` |
| L07 | Waiting time of an account deletion without unlock. Less than 1 day stops the start | 7 days | `retention.deletion-wait` | `vault-service` |
| L08 | Failed unlocks per user | 10 in 10 min, then 429 for 10 min | `checks.max-failed` | `vault-service` |
| L09 | Unlock methods | exactly 1 active of each kind; max 2 rows of each kind, the second only during a replacement | fixed in the database | `vault-service`, PostgreSQL |
| L10 | Batch of a key change | 500 rows | `key-change.batch` | `vault-service` |
| L11 | File size | 50 MB (50,000,000 bytes) | `upload.max-bytes` | `web`, `vault-service` |
| L12 | Pages per file | 200 | `upload.max-pages` | `SCAN` |
| L13 | Files per upload action | 100 | `upload.max-files` | UI, `vault-service` |
| L14 | Parallel upload streams per user | 3 | `upload.parallel` | `vault-service` |
| L15 | Original files per vault | 5 GB (padded size). With files on their way and failed ones, max 3 files of 50 MB more (L14, L11; part 05, section 3.2). Old files after "lost or stolen" (L74) come on top | `upload.max-vault-bytes` | `vault-service` |
| L16 | Documents and pages per vault | 5,000 and 25,000 | `upload.max-documents`, `upload.max-vault-pages` | `vault-service` |
| L17 | Part size of the file encryption | 1 MiB | fixed in suite 1 | `vault-crypto` |
| L18 | Unfinished upload is deleted after | 1 h | `upload.unfinished` | `vault-service` |
| L19 | Page image | longest side 2,000 px, max 2 MB | `upload.image-side` | `docproc`; gateway: only the 2 MB |
| L20 | JSON request body | 1 MiB | `web.max-json` | `vault-service` |
| L21 | Page size of lists | 50, max 200 | `web.page-size` | `vault-service` |
| L22 | Idempotency key is kept | 24 h | `web.idempotency` | `vault-service` |
| L23 | Name, label, issuer / note, question | 200 / 4,000 characters | - | `vault-service` |
| L24 | Request rate per user | 20 per second, peak 60 | `web.max-rate` | `vault-service` |
| L25 | Search text | 200 characters, 10 words | - | `vault-service` |
| L26 | Life of an export plan | 4 h | `export.plan-ttl` | `vault-service` |
| L27 | Time for the index save at a lock | 3 s | `index.save-at-lock` | `vault-service` |
| L28 | OCR confidence below which a value is `UNCLEAR`: amounts (`MONEY`) / all other values | 95 / 80 of 100 | `upload.min-confidence-money`, `upload.min-confidence` | `vault-service` |
| L29 | Bank statement import | 60 pages, 20 MB unpacked, ratio 200, XML depth 50, 200 values | in the pack and `docproc` | `docproc` |
| L30 | Pages per OCR job | 40 | `jobs.ocr-pages` | `vault-service` |
| L31 | Run time of a job | 30 min | `jobs.max-run` | runner, `vault-service` |
| L32 | Runner asks for a job | every 3 s | `runner.poll` | runner |
| L33 | Heartbeat / lease | 15 s / 90 s | `jobs.heartbeat`, `jobs.lease` | runner, `vault-service` |
| L34 | Life of a job token before the first use | 5 min | `jobs.token-ttl` | `vault-service` |
| L35 | Technical tries / pause | 3 / 30 s, then 2 min | `jobs.max-tries`, `jobs.pause` | `vault-service` |
| L36 | Parallel units per runner / per vault | 2 / 2 | `runner.parallel`, `jobs.parallel-per-vault` | runner, `vault-service` |
| L37 | Locked result of a job, all parts | 200 MB | `jobs.max-result` | gateway, `vault-service` |
| L38 | Resources of `docproc` | 4 CPU, 4 GiB, 512 processes | `runner.docproc.*` | runner |
| L39 | Resources of `agent` / `gateway` | 1 CPU, 1 GiB / 0.5 CPU, 192 MiB | `runner.agent.*`, `runner.gateway.*` | runner |
| L40 | Age of virus signatures | max 7 days | `runner.max-signature-age` | `docproc` |
| L41 | Job packet | 4 MiB | `jobs.max-packet` | `vault-service` |
| L42 | Start of a unit, probe included | 3 min | `runner.start-timeout` | runner |
| L43 | Outputs per job | 41 | `jobs.max-outputs` | gateway, `vault-service` |
| L44 | Locked result document, without the outputs | 16 MiB | `jobs.max-result-body` | gateway, `vault-service` |
| L45 | One AI request: wait / size of the answer | 5 min / 2 MiB | `gateway.ai-timeout`, `gateway.max-response` | gateway |
| L46 | OCR time per page | 120 s | `jobs.page-timeout` | `docproc` |
| L47 | Pixels of one page | 100 million | `jobs.max-page-pixels` | `docproc` |
| L48 | Packets per attempt with the same public key | 3 | fixed | `vault-service` |
| L49 | Network probe before the work | 5 rounds, max 60 s | `runner.probe.rounds`, `runner.probe.deadline` | probe |
| L50 | Documents per agent run | 50 | `ai.max-documents` | `vault-service` |
| L51 | Turns / tool calls per run | 20 / 40 | `ai.max-turns`, `ai.max-tool-calls` | `agent` |
| L52 | Size of one tool result | 16 KiB | `ai.max-tool-result` | `agent` |
| L53 | Output tokens per AI call | 4,096 as default. The profile of a model can set another number; hidden thinking and answer share it | `ai.max-output-tokens` | gateway |
| L54 | AI request body | 8 MiB | `gateway.max-body` | gateway |
| L55 | AI cost per user and month | CHF 20.00 | `ai.month-limit` | `vault-service` |
| L56 | Warning of the AI cost | 80% | `ai.month-warning` | `vault-service` |
| L57 | Large change between years | more than 20% and more than CHF 500 | in the pack | pack |
| L58 | Answer of a run: statements / proposals / characters of a quote | 25 / 20 / 20 to 500 | fixed in the schema of `agent-result` | `agent`, checker |
| L59 | AI calls per job: `SPLIT`, `EXTRACT` / agent run | 3 / 30 | `ai.max-calls` | gateway |
| L60 | Memory of one open index at rest / all open indexes | 256 MiB / 1 GiB | `index.max-vault`, `index.max-total` | `vault-service` |
| L61 | Open vaults at the same time | 8 | `index.max-open-vaults` | `vault-service` |
| L62 | Search and document list answer | 500 ms | - | test |
| L63 | Opening a full vault | 5 s | - | test |
| L64 | Export part | 1 GB | `export.part-bytes` | `vault-service` |
| L65 | Warning for the operator: a price is older than | 90 days | `ai.price-max-age` | `vault-service` |
| L66 | Memory of one index during a rebuild or a merge | 320 MiB | `index.max-rebuild` | `vault-service` |
| L67 | Changed records in the change feed of one user | 1,000 | - | `vault-service` |
| L68 | Changed records in the change feeds of all users | 20,000 | - | `vault-service` |
| L69 | A change feed that nobody reads is kept | 1 h | - | `vault-service` |
| L70 | Access log is kept | 12 months | `retention.access-log` | clean-up job |
| L71 | Finished job rows are kept | 30 days | `retention.jobs` | `vault-service` |
| L72 | Backups are kept | 35 days | part 09 | backup job |
| L73 | Delete list is kept | 40 days | `retention.delete-list` | `vault-service` |
| L74 | Old S3 objects after "lost or stolen" | 35 days | `retention.old-objects` | `vault-service` |
| L75 | Blocks of one page | 5,000 | fixed in the schema of the page set | `docproc`, `vault-service` |
| L76 | An S3 object without a row is due when its row is missing, and the object is there, for more than | 7 days | - | `vault-service` |
| L77 | No S3 object without a row is due after a new marker of the bucket for | 35 days | - | `vault-service` |
| L78 | S3 objects without a row that are no reason to stop | 3, or 1% of all objects, but not more than 20 | - | `vault-service` |
| L79 | A broken count of the S3 objects gets a log line of its own when the last full count is older than | 3 days | - | `vault-service` |
| L80 | The wait of all S3 objects without a row starts again when the last full count is older than | 2 days | - | `vault-service` |
| L81 | S3 objects without a row whose wait is remembered | 1,000 | - | `vault-service` |
| L82 | Pixels of one picture inside a PDF: JPEG 2000 / each other form | 75 million / 300 million | fixed | `docproc` |
| L83 | S3 takes no part of a file that is sent to it. The wait for the browser does not count (part 05, section 4) | 30 s | - | `vault-service` |
| L84 | The backup job stops only when more of the objects in its copy are gone in one run than this part, and more than L85. The stop stays until a person signs, also when the part gets smaller | 20% | fixed | backup job |
| L85 | The backup job stops only when more objects of its copy are gone in one run than this number, and more than L84. Exactly 10 never stop it | 10 | fixed | backup job |
| L86 | Connections that wait for their end after the answer to a body that nobody reads (part 01, section 13). One more is closed at once | 200 | - | `vault-service` |
| L87 | Part of a page that all its broken pictures cover together. Up to it each gets a grey box and the page is `unsure`; above it nobody can draw the page (part 05, section 6.3) | 5% | fixed | `docproc` |
| L88 | Export plans of all users in the memory. One more ends the oldest one (part 05, section 18.1) | 20 | - | `vault-service` |

---

## 15. UI pages

Router: browser paths (no `#`). Paths hold only opaque IDs. "Needs" uses the codes of section 8; the page shows the login, first run or unlock page if the state is lower. The page title is the page name only, never a file name, person or year.

| ID | Path | Page | Needs | Main requirements |
|---|---|---|---|---|
| P01 | `/welcome` | Start page with login button | A | FR-01 |
| P02 | `/setup` | First run, step by step | L | FR-03, FR-05, FR-11, FR-17 |
| P03 | `/unlock` | Unlock with the vault code or the recovery key | S | FR-02 |
| P04 | `/` | Home: next steps, open items, state of the current year | V | FR-30, FR-32 |
| P05 | `/documents` | Document list, filters, upload panel | V | FR-20, FR-35, FR-41 |
| P06 | `/documents/:documentId` | Document and values side by side | V | FR-27, FR-28 |
| P07 | `/uploads/:uploadId/split` | Split a scan | V | FR-25 |
| P08 | `/search` | Full-text search | V | FR-40, FR-42 |
| P09 | `/years` | List of years | V | FR-33 |
| P10 | `/years/:periodId` | Overview of a year | V | FR-87 |
| P11 | `/years/:periodId/checklist` | Checklist | V | FR-30 |
| P12 | `/years/:periodId/return` | Fill guide (content from the pack) | V | FR-80, FR-81, FR-89 |
| P13 | `/years/:periodId/return/attachments` | Attachments | V | FR-82 |
| P14 | `/frozen/:frozenFilingId` | Frozen return | V | FR-83 |
| P15 | `/years/compare` | Compare years (S) | V | FR-88 |
| P16 | `/analyst` | Ask, list of runs | V | FR-60, FR-64, FR-66 |
| P17 | `/analyst/:runId` | Answer, citations, proposals | V | FR-61 to FR-65 |
| P18 | `/questions` | Open questions | V | FR-67 |
| P19 | `/sources` | Official sources | L | FR-50 |
| P20 | `/sources/:versionId` | One source, with the cited place | L | FR-61 |
| P21 | `/activity` | Access log and jobs | L | FR-32, FR-90 |
| P22 | `/settings` | Language, theme | L | FR-13 |
| P23 | `/settings/keys` | Replace the vault code or the recovery key, key change | S | FR-04, FR-14 |
| P24 | `/settings/sessions` | Open sessions | L | FR-15 |
| P25 | `/settings/ai` | Provider, consents, cost, limit | L | FR-71, FR-92 |
| P26 | `/settings/export` | Export | V | FR-09 |
| P27 | `/settings/account` | Delete the account | L | FR-16 |
| P28 | `/admin/corpus` | Corpus editor: sources | CE | FR-55 |
| P29 | `/admin/corpus/:sourceId` | Corpus editor: versions, compare, approve | CE | FR-55 |
| P30 | `/admin/operations` | Operator page | OP | FR-91 |
| P31 | `/privacy` | Privacy notice, promises of architecture.md 4.2 | A | NFR-31, NFR-32 |
| P32 | `*` | Page not found | A | - |

Fixed dialogs: `D-LOCK-WARNING`, `D-FRESH-CHECK`, `D-AI-CONSENT`, `D-RUN-APPROVAL`, `D-CONFLICT` (version conflict), `D-DELETE`.

UI folders: `app`, `session`, `api`, `design`, `i18n`, `features/<name>`, `packs/ch-zh-tax`, `test`. Only `api` calls `fetch`. Only `session` touches the unlock secret and the unlock key. A feature does not import another feature. The core does not import a pack except through `packs/registry.ts`.

Token names that the brand book must deliver (light and dark). No part names a colour value:

- Colour: `--color-bg`, `--color-surface`, `--color-surface-raised`, `--color-sunken`, `--color-ink`, `--color-ink-muted`, `--color-line`, `--color-line-strong`, `--color-primary`, `--color-primary-soft`, `--color-on-primary`, `--color-accent`, `--color-on-accent`, `--color-focus`, `--color-info`, `--color-success`, `--color-warning`, `--color-danger` (each of the last four also with `-soft`), `--color-citation`, `--color-locked`, `--color-open`.
- Value states: `--color-machine`, `--color-calculated`, `--color-checked`, `--color-unclear`. Always with an icon and a word.
- Brand additions: the names `--brand-*`, listed in [the brand rules, section 3](../../design/brand/BRAND.md#3-colour).
- Other: `--space-1` to `--space-12`, `--radius-sm`, `--radius-md`, `--radius-lg`, `--radius-full`, `--shadow-1` to `--shadow-3`, `--font-body`, `--font-display`, `--font-mono`, `--text-xs`, `--text-sm`, `--text-base`, `--text-lg`, `--text-xl`, `--text-2xl`, `--text-3xl`, `--text-4xl`, `--leading-body`, `--leading-tight`, `--motion-fast`, `--motion-base`, `--motion-slow`, `--ease-standard`, `--z-base`, `--z-sticky`, `--z-overlay`, `--z-dialog`, `--z-toast`.

---

## 16. Core and pack

A pack is a pure library. It has no input or output, no clock, no log, no network, no database, no thread and no random number. The core gives it opened data and gets data back. The core finds packs with `java.util.ServiceLoader<Pack>` and uses only those in `docvault.packs.enabled`. Each pack passes the contract test T-PAC-01 (`PackContract`). It is a test fixture of `pack-api`, so other modules use it only in tests.

```java
package docvault.pack.api;

public interface Pack {
    PackInfo info();

    // Documents and values
    List<DocumentTypeDef> documentTypes();
    List<FieldDef> fields();
    SplitDef split();
    Optional<ExtractionDef> extraction(String documentTypeId);
    List<CalculatedValue> calculatedValues(YearFacts facts);

    // Years
    YearSupport yearSupport(int year);
    List<ChecklistItem> checklist(YearFacts current, Optional<YearFacts> previous);
    Overview overview(YearFacts facts);
    List<Finding> findings(YearFacts current, Optional<YearFacts> previous);

    // Return
    List<OwnEntryDef> ownEntries(int year);
    List<ConstantDef> constants(int year);
    Guide guide(YearFacts facts, List<OwnEntry> entries);
    List<Attachment> attachments(YearFacts facts, Guide guide);
    Optional<String> germanText(String key);

    // Analyst
    AgentDef agent(int year);
    List<SourceNeed> sources(int year);

    // Machine-readable statements (priority S)
    default Optional<StatementImportDef> statementImport() { return Optional.empty(); }
}

public record PackInfo(String id, String version, String nameKey, String currency,
                       List<String> documentLanguages, List<String> jurisdictions) { }

public enum YearSupport { FULL, ARCHIVE_ONLY, NOT_SUPPORTED }
public enum ValueType { MONEY, NUMBER, PERCENT, DATE, YEAR, TEXT, IDENTIFIER, YES_NO }
public enum ValueState { MACHINE, UNCLEAR, CALCULATED, CHECKED }
public enum ItemState { PRESENT, MISSING, TO_CHECK, NOT_NEEDED }
public enum GuideFieldState { EMPTY, NEEDS_CHECK, READY, IMPORT_IN_FORM, NOT_SUPPORTED }

public record Money(BigDecimal amount, String currency) { }

public record DocumentTypeDef(String id, String nameKey, String originalName,
                              List<String> fieldIds, List<String> duplicateFieldIds) { }
public record FieldDef(String id, String nameKey, String originalName, ValueType type,
                       boolean keyAmount, boolean perPerson) { }
public record SplitDef(String instructionsVersion, String instructions) { }
public record ExtractionDef(String instructionsVersion, String instructions, String answerSchemaJson,
                            boolean usePageImages) { }

public record YearFacts(int year, List<PersonFact> persons, List<DocumentFact> documents) { }
public record PersonFact(UUID personId, String role, Optional<Integer> birthYear) { }
public record DocumentFact(UUID documentId, String documentTypeId, Optional<UUID> personId,
                           Optional<String> issuer, boolean issuerChecked,
                           List<ValueFact> values) { }
public record ValueFact(UUID valueId, String fieldId, ValueType type, String text,
                        Optional<Money> money, ValueState state,
                        Optional<UUID> personId, Optional<Integer> row) { }

public record CalculatedValue(UUID documentId, String fieldId, Money money, List<Step> steps) { }
public record Step(String labelKey, String operation, List<Operand> operands, Money result) { }
public record Operand(Optional<UUID> valueId, Optional<String> constantId, Optional<String> refId,
                      Optional<Money> money, Optional<BigDecimal> number) { }

public record ChecklistItem(String id, String nameKey, ItemState state, List<UUID> documentIds,
                            boolean seenInPreviousYear, Optional<UUID> personId, Optional<String> issuer) { }
public record Overview(List<OverviewSection> sections, int uncheckedValues) { }
public record OverviewSection(String id, String nameKey, Optional<Money> total, List<UUID> valueIds) { }
public record Finding(String id, String kind, String textKey, List<UUID> valueIds, List<UUID> documentIds) { }

public record Guide(String formNameKey, List<GuideSection> sections) { }
public record GuideSection(String id, String nameKey, String originalName, List<GuideField> fields) { }
public record GuideField(String id, String nameKey, String originalName, GuideFieldState state,
                         Optional<Money> amount, Optional<String> text, List<Step> steps,
                         List<UUID> valueIds, List<String> sourceNeedIds, Optional<String> noteKey) { }
public record ConstantDef(String id, String sourceNeedId, String place) { }
public record OwnEntryDef(String id, String nameKey, boolean money) { }
public record OwnEntry(String fieldId, Optional<Money> amount, Optional<String> text, Optional<String> note) { }
public record Attachment(String id, String nameKey, List<UUID> documentIds, boolean required,
                         List<ListRow> rows) { }
public record ListRow(Optional<LocalDate> date, Optional<String> receiver, Optional<String> nameKey,
                      Optional<Money> amount, Optional<UUID> documentId, List<UUID> valueIds,
                      boolean needsCheck) { }

public record AgentDef(String instructionsVersion, String instructions, List<String> jurisdictions) { }
public record SourceNeed(String id, String publisher, String titleKey, String jurisdiction,
                         int validFromYear, Optional<Integer> validToYear) { }
public record StatementImportDef(String schemaName, List<String> schemaVersions, Map<String, String> fieldMapping) { }
```

Rules:

1. All IDs of a pack start with the pack ID: `ch-zh-tax.salary_certificate`. `Finding.kind` is `MISSING_PAPER`, `LARGE_CHANGE` or `POSSIBLE_DEDUCTION`.
2. The core knows the shapes above. It never tests for a special ID of a pack.
3. Text for people is a key. The texts are in `ui/src/packs/<pack ID>/` in both languages. `originalName` is the official German name and is never translated.
4. A pack never sets `CHECKED`. A guide field is `READY` only if all its values count as checked (9.6).
5. The core checks each answer of a pack: known IDs only, no document in a checklist item that says there is none, money in the currency of the pack, and no `READY` field with an unchecked value.
6. Instructions and answer schemas travel in the job packet. `docproc` and `agent` hold no text of a pack.
7. The version of the pack is stored in each value set, return and frozen return.
8. Tax constants (limits, rates) are in the pack, each with a `SourceNeed` ID and a year. No constant comes from memory; the corpus must hold its source.
9. `PersonFact.role` is one of the words in 9.9.
10. An `Operand` holds exactly one of `money` and `number` (days, km, percent, counts). `refId` names an own entry or another guide field.
11. `ValueFact.personId` is the person that is named at this value. Empty: nobody named one there, and then the person of the document counts. It can also be the person of the document: two amounts of one field on one paper can need two names (part 07, sections 9.1 and 11). So no writer leaves out a name because it is equal to the person of the document, and none fills an empty one with it. `ValueFact.row` groups values of one line of a paper, for example one account.
12. A line with two columns (state tax and federal tax) is two guide fields. Their IDs end in `.state` and `.federal`.
13. If the current corpus release has no approved source for a `sourceNeedId` of a `READY` field, the package `period` lowers the field to `NEEDS_CHECK`.
14. A pack uses only `java.lang`, `java.math`, `java.text`, `java.time`, `java.util` with `function`, `regex` and `stream`, and `docvault.pack`. T-ARC-35 finds each other package, and also what breaks the first sentence of this section inside of these, for example `now()`, `Random`, `System` or the default language and time zone of the computer.
15. The records refuse a wrong form with an `IllegalArgumentException`, and its text never holds a value: an empty text (only an `UNCLEAR` value can have none, because nobody could read it), a currency that is not three capital letters, a `YearFacts.year` outside 1900 to 2100, an unknown `Finding.kind` or `PersonFact.role`, an `Operand` against rule 10, `money` in a `ValueFact` that is not `MONEY`, a number of unchecked values below 0, a `SourceNeed` that ends before it starts, a `ListRow` with a receiver and a `nameKey`, a `ListRow` with a document that its `Attachment` does not name. They copy each list. The core checks all else (rule 5).
16. `ownEntries(year)` lists each own entry that a return of this year can hold, each by its full ID. The core learns the valid IDs only from this list. It compares two things with it: the entries of `PATCH /api/filings/{filingId}` (03, section 14) and a proposal `OWN_ENTRY` (06, section 14.2). `money` = true: the entry holds an amount and no text. False: a text and no amount. No ID is twice in the list or also in `fields()`. A year without a return gives an empty list.
17. The core does not know which words or numbers a text of an own entry may hold. The pack treats a text that it cannot read like a missing entry, so the line is `NEEDS_CHECK`.
18. A new version of a pack can drop an own entry. A stored entry with an ID that is no longer in the list stays in the return, but `guide` does not get it. The return is not `READY` until the user removes it. So no typed amount disappears in silence.
19. **List rows.** An attachment that the form asks for as a list has `rows`; for all others the list is empty. One `ListRow` is one line of the printed table: date, receiver, amount and document. `receiver` is content from a paper, for example its issuer. A row without a receiver can say with `nameKey` what it is, for example a cost that the user typed. What is not known is an empty `Optional` and is shown as `—`, never as 0 or as a guessed date.
20. `valueIds` are the values behind the row. `needsCheck` is true if one of them does not count as checked. The core refuses a row that says false and has such a value. The core also adds the amounts to the total of the list; neither the pack nor the browser does. This total holds also the rows with `needsCheck`, and the page says how many amounts are not checked. A freeze refuses such a row, so a frozen total has only checked amounts.
21. **German texts.** `germanText(key)` gives the German text of a key. The core asks only for the frozen copy (table below). It must know each key that `guide`, `attachments` and `ownEntries` can give, for each year that is not `NOT_SUPPORTED`; for another key it can be empty. The text is the same as in the German messages of the UI: T-PAC-08 compares the two. T-PAC-01 finds a missing text. A key without a text is a fault of the pack: the freeze gives `internal_error` and makes no copy.
22. **Constants.** `constants(year)` lists each constant that a step of this year can name with `constantId`. The core refuses a step with another ID. `place` is the place in the source as a short text in the language of the source, for example a printed page number and a line. It is not the page number of the file: that number belongs to the stored source version, and the pack does not know it. So a page shows the text and opens the source at its start. The value of a constant is in the `Operand`. The core finds the source version by `sourceNeedId`, as in rule 13.
23. **Name of the issuer.** `DocumentFact.issuerChecked` is true if a person checked the name, or checked that there is none, and no newer reading says something else. Without it, a name can be a wrong reading, so it is no proof that two papers are of two issuers. Type, year and person have no such mark. If one of them is not checked, no value of the paper is `CHECKED`. Exception: in a vault with one person, the person of the paper needs no check (part 05, section 12.1). An unchecked issuer lowers no value, because one paper alone does not need its name.

**Where each German label of a frozen copy comes from.** The server collects all of them at the freeze. The request holds only the version, the filing date and the receipt (03, section 14), so no text of a browser becomes a part of the copy.

| Label | Source | Place in `FrozenFilingContentV1` (02, section 9) |
|---|---|---|
| Section and line, official name | `originalName` of `GuideSection` and `GuideField` | `guide` |
| Form, section and line, explanation | `germanText` of `formNameKey` and `nameKey` | `texts` |
| Step of a calculation | `germanText` of `Step.labelKey` | `texts` |
| Note at a line | `germanText` of `noteKey` | `texts` |
| Place of a constant | `ConstantDef.place` | `place` in `constants` |
| Used value | `FieldDef.originalName` | `name` in `values` |
| Own entry | `germanText` of `OwnEntryDef.nameKey` | `name` in `ownEntries` |
| Attachment and list | `germanText` of `Attachment.nameKey` | `name` in `attachments` and `lists` |
| Row of a list without a receiver | `germanText` of `ListRow.nameKey` | `name` in the row |

`texts` holds the text of each key in `guide`. A typed text of an own entry stays as it is, also a code like `YES`. If it is the ID of a person or holds one, the page shows the name from `persons` in its place. So the copy needs no pack, and a later version of the pack never changes it.

UI side:

```ts
export interface UiPack {
  id: string;
  messages: Record<'de' | 'en', () => Promise<Record<string, string>>>;
  returnPage?: React.LazyExoticComponent<React.ComponentType<{ filingId: string }>>;
}
```

If `returnPage` is missing, the core draws the guide from the data of `/api/filings/{filingId}/guide`. The messages are plain texts without HTML. The `returnPage` of a pack brings the kinds and help texts of its own entries.

`packs/registry.ts` holds the list of packs. It loads the texts of a pack in one language when a page first needs them. A key without a text, or a pack that the app does not know, shows `value.unknown_name`, never the key and never an error screen.

---

## 17. Shared crypto names

Part 01 owns formats and labels. These names are fixed for all parts:

| Name | Value |
|---|---|
| Suite 1, seal | HPKE base mode, RFC 9180: KEM `0x0020` (X25519, HKDF-SHA256), KDF `0x0001` (HKDF-SHA256), AEAD `0x0002` (AES-256-GCM). Tink, no prefix: `encapsulated key + ciphertext`. All bindings are in `info`; the HPKE check data is empty |
| Suite 1, lock | AES-256-GCM, 96-bit random nonce, 128-bit tag. Max 16 MiB of plain data; larger data uses stream |
| Suite 1, stream | Tink AES-GCM-HKDF streaming: 256 bit, HKDF-SHA-256, parts of 1 MiB |
| Suite 1, derive | HKDF-SHA-256 |
| Suite 1, check value | HMAC-SHA-256 |
| Record type in check data | The table name without the schema, for example `upload` |
| Part in check data | `content` (file, text, layout), `values`, `key`, `result`, `session` |
| HKDF label form | `docvault/v1/<purpose>`. Purposes: `unlock-key`, `method-key-pair`, `method-list`, `session-lookup`, `session-lock`, `result-key` |
| HPKE `info` form | `docvault/v1/seal/method` or `docvault/v1/seal/job-packet`, followed by the bound IDs in the fixed encoding |
| Corpus signature | ECDSA P-256 with SHA-256, 64 bytes (`r` and `s`). Labels `docvault/v1/sign/corpus-version` and `docvault/v1/sign/corpus-release`. The signed fields and their order are in 06, section 16.4 |

A sandbox never gets the vault key, a method key or a session secret. It gets data keys, and one result key and one output key for its attempt. Both come from the result secret with the purpose `result-key`; a bound field says `RESULT` or `OUTPUT`.

---

## 18. Access log actions

Fixed list. A row holds time, `LogUserId`, action, record ID, session ID, and for `VAULT_LOCKED` the reason (9.2). No text, and never the ID of the vault (part 02, section 14.2).

`LOGIN`, `LOGOUT`, `VAULT_CREATED`, `VAULT_UNLOCKED`, `VAULT_UNLOCK_FAILED`, `VAULT_LOCKED`, `RECOVERY_KEY_USED`, `OLD_METHOD_USED`, `METHOD_ADDED`, `METHOD_REMOVED`, `VAULT_CODE_REPLACED`, `RECOVERY_KEY_REPLACED`, `KEY_CHANGE_STARTED`, `KEY_CHANGE_DONE`, `UPLOAD_STORED`, `DOCUMENT_OPENED`, `DOCUMENT_DELETED`, `PERIOD_DELETED`, `JOB_PACKET_GIVEN`, `CONSENT_GIVEN`, `CONSENT_WITHDRAWN`, `AGENT_RUN_STARTED`, `PROPOSAL_DECIDED`, `RETURN_FROZEN`, `FROZEN_RETURN_DELETED`, `EXPORT_STARTED`, `ACCOUNT_DELETION_PLANNED`, `ACCOUNT_DELETION_CANCELLED`, `ACCOUNT_DELETED`, `SECURITY_ALARM`.

Later: `MEMBER_INVITED`, `MEMBER_REMOVED`.

---

## 19. Changes and open decisions

**Change rule:** a change of a name, state, path, code or limit is made here first, in the same pull request as the part that needs it. A used code or number is never used again for something else.

**Open owner decisions that touch the specification** (see [decisions.md](../decisions.md)):

| No. | Topic | What the parts must do |
|---|---|---|
| D3 | AI provider by default | No built-in default. Write for one chat completions provider; name others only as options |
| D6 | Host names | Use `docvault.public-origin`. Never a real domain name. A new host name does not stop the unlock; the user changes the website in the password app |
| D13 | Product name | Use "the app" or the text key `app.name` |
| D14 | Import after the lock | Base rule of 10.2. Only part 04 describes the other answer, marked "not decided" |

**Not verified, and used here:**

- A second HTTPS server with its own port inside one Quarkus service (13.3).
- Filling of the vault code by password apps on `app.localhost` (13.3).
- Tink in the product code: equal bytes in Java and Python (17). A trial with both languages passed (01, section 23).
- All limits with (T) (14).
