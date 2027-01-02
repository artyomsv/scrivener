# Specification 10: testing and quality

Status: design phase, 23.12.2026. No code and no test exists. The shared contracts are in [README.md](README.md). (T) marks a target that nobody measured. "Not verified" marks a fact that nobody tested.

This part owns the test tiers, the architecture rules, all special tests, the test data rules, the form of the spikes, and the trace from each requirement to its test. Other parts have a list of cases for their topic (for example part 01, section 21; 02, section 16; 04, section 28; 06, section 20; 07, section 21). Those cases belong to the test areas here; where a detail differs, the owner of the topic wins. How CI runs them is in [09-build-deploy-operate.md](09-build-deploy-operate.md), section 5.

Contents: 1 Rules. 2 Tiers. 3 Test data. 4 Architecture tests. 5 Crypto. 6 Isolation. 7 Stolen copy. 8 Canary. 9 Key change. 10 Unlock and sessions. 11 Uploads, documents, search. 12 Jobs, sandbox, gateway. 13 Analyst, corpus, pack. 14 User interface and accessibility. 15 Performance. 16 AI quality. 17 Operation. 18 Tests by hand. 19 Spikes. 20 Definition of done. 21 Trace. 22 Not verified. 23 Build slices.

---

## 1. Rules

1. **Every guard has a test that fails without the guard.** For a scan this means a self-test with a planted fault.
2. **Every search for "nothing found" has a positive control.** The same tool must first find a planted marker in the same kind of place. A broken search looks like a clean system.
3. A test names the rule as a sentence: `aSecondPublicKeyStopsTheJob`.
4. A security test runs against the production images, not against a test build. There is no switch in the product code for tests.
5. No test uses the internet, except the AI quality test. AI and other foreign services are small fake servers.
6. No test needs a secret of a real system.
7. Time is not waited for. Services take the time from the database; service tests set times in the row. Only the stack tests use short configured limits, for example an idle time of 5 seconds.
8. A test that fails sometimes is a fault. It is repaired or removed within 7 days (T), with an issue. Automatic repeats are off, except one repeat in the nightly browser tests, which is reported.
9. Each test carries the IDs of its requirements: `@Covers({"NFR-14"})` in Java (`docvault.arch.Covers`), the tag `@NFR-14` in Playwright, `@pytest.mark.covers("NFR-14")` in pytest. T-ARC-25 compares them with section 21.
   A test also names its own ID, if it has one: at the start of its comment (`/** T-GTW-05: ...`), or at the start of its title in TypeScript and JavaScript. An ID in the middle of a sentence does not count.
10. No percentage target for coverage. The rule is the trace in section 21. The report of covered lines is shown for `vault-crypto`, all `dao` packages and the checker; a new uncovered branch there needs a reason in the review.

Test IDs have the form `T-<area>-<number>`. An ID is never used again for another test.

---

## 2. Tiers

| Tier | Task | The test owns | Tools | When | Time (T) |
|---|---|---|---|---|---|
| 1 Fast | `testFast`, Vitest, pytest | Nothing outside the process | JUnit 6, Testing Library | Each pull request | 3 min |
| 2 Service | `testServices` | Starts PostgreSQL, S3 and Keycloak in containers | Quarkus test, Testcontainers, WireMock | Each pull request | 10 min |
| 3 Stack | `testStack` | Gets the running local stack with all images | JUnit, HTTP client; no product module except `vault-crypto` in the stolen copy test | Short set in each pull request, full set nightly | 10 / 60 min |
| 4 Browser | Playwright in `e2e` | Gets the same stack | Chromium; at night also Firefox and WebKit | Short path in each pull request, full set nightly | 5 / 60 min |
| 5 Cluster | `testKubernetes` | Gets a kind cluster | kind, Calico, Cilium | When sandbox, runner or chart change; nightly | 45 min |
| 6 Quality | `ai-quality.yml`, own tag in `stack-tests` | Gets a running stack, an AI key and official samples | Own small program | By hand, before each change of model, prompt or corpus | 120 min |
| 7 By hand | - | Real devices, real papers | Check list | Before a release and at the gate | - |

Rules for tier 2:

- Identities have a real `sub` claim. A test identity with only a name must be refused, because no `sub` means no access.
- Row-level security, roles and the CSRF filter are always on. Tests connect with `docvault_app`, never with the owner role.
- Scheduled work is off. A test calls the method itself.
- At least one job uses a real Keycloak container: login, second factor, token renewal, logout, back-channel logout.

---

## 3. Test data

| Kind | Rule | Place |
|---|---|---|
| Made files | Written by our own script `tools/test-files` from templates: a PDF with a text layer, a scan, a photo, a file with several papers. Names start with `TEST-`, amounts CHF 0.00 or 0.01, dates 1970-01-01, text "TEST PAPER, NOT A REAL DOCUMENT" on each page | `testdata/made/` |
| Leak markers | `CANARY-<area>-<16 random characters>`, new for each run | only in the running test |
| Format samples | One locked record per format version, with the `TEST-` key beside it | `testdata/formats/` |
| Official samples | Unchanged files of an authority, with address, date, hash and the permission to store them. If the permission is not clear, the file is not in Git; a script loads it and checks the hash. A pull request loads only new and changed rows of the list, the weekly run all (part 11, section 4.11) | `testdata/official/` |
| Question sets | Sets E3 to E5 of part 06, section 18.1, with a version. Facts only from an official source, with file and page. `tools/quality` checks the form and the frozen state | `testdata/quality/` |
| Hostile files | Made by our script at test time. For the virus test the EICAR test text. No real virus | made at run time |
| Large vault | 5,000 documents, 25,000 pages. Text = sentences from approved official sources in random order, names `TEST-...` | made at run time |
| Real papers | None for now (decision of 24.12.2026, part 06, section 18.1). Else only with written consent, encrypted, on the owner system. Never in Git, CI or the `test` stage (NFR-40) | outside the repository |

- `TEST-` rows in the `owner` stage are not permitted. So the smoke test after an update has no login and no data (part 11, section 11.5). A smoke test with an own `TEST-` user and vault runs only on the stage `test`, and deletes its document.
- The words "salary", "tax" and similar in a made file are fine. A made file must never look like a paper of a real company, bank or office: no real logo, name or number.
- `ci/made-files.sh` writes the made files again and compares each byte with `testdata/made/`. It looks for the TEST line on each page, also on a scan and a photo, and refuses each other number. The rules for a new file are in [testdata/README.md](../../testdata/README.md).
- Clean-up of a shared test system: `docker compose down --volumes`, or delete the namespace.

---

## 4. Architecture tests (`arch`)

They read the files of the repository as text, so they see Java, SQL, YAML, Dockerfiles and Markdown. The helper that finds the repository root and removes comments exists once. All scanned files are declared as inputs of the Gradle task; without this, Gradle reports an old "pass". Each rule has a self-test (rule 1), and a list of exceptions in which an unused entry fails.

| ID | Rule |
|---|---|
| T-ARC-01 | Module dependencies are only those of README 3.1. Nobody depends on `vault-service` or `sandbox-runner`; the pack is `runtimeOnly`; test fixtures are only for tests |
| T-ARC-02 | `sandbox-*` and `gateway` have no path to `vault-crypto` or Tink, also not over another module or a lock file |
| T-ARC-03 | The core does not name the pack, and has no text "tax", "zurich", "steuer", "ech-0" in code, tables or paths. `docproc` and `agent` too. "Syntax" is permitted, and comments in Java, SQL, YAML and shell files |
| T-ARC-04 | Tink and `javax.crypto` only in `vault-crypto`, with the exceptions of README 3.1, rule 4. In `docproc` only `crypto.py` imports a library for crypto |
| T-ARC-05 | SQL text, `java.sql` and `javax.sql` only in `dao` packages and `docvault.service.db`. No SQL text is joined with a value: SQL is a private constant of its class, made only from texts and constants of this class, and goes unchanged into a call |
| T-ARC-06 | Loggers and `System.out` only in `SafeLog`, and in `GatewayLog` of `gateway`. No `getMessage()` of an exception goes into a log or an answer |
| T-ARC-07 | A feature package does not use the `dao` of another feature. A REST class does not use a `dao`. Exception: `VaultRef` (02, section 5), but not in a REST class. Only `OpenVault`, `SessionOwner` and `DeletionTask` implement `KnownUser` (02, section 4) |
| T-ARC-08 | Each REST method names its minimum state or role with `@Needs`, and it is the one of README, section 8. It has `@FreshCheck` exactly when the state there names `V+F`, with the purposes of the table in part 01, section 14. The two documents must name the same actions. The path is a plain text in `@Path`. Its operation ID has an entry in the isolation list `isolation.yaml` (section 6.2) |
| T-ARC-09 | All GET methods are in the list `arch/src/test/resources/get-methods.txt` with "no effect", "access log line", "logout" or "fresh login". No other entry kind exists. Only `/api/auth/logout` has "logout", and only `/api/auth/login` has "fresh login" |
| T-ARC-10 | Each table with access V or U has ENABLE, FORCE and exactly the policies of part 02, section 7, in the migrated database. No role of the service owns a table, has BYPASSRLS or may TRUNCATE. Runs in tier 2 against the catalog of a real database |
| T-ARC-11 | The list in architecture.md 4.9 and the readable columns of the migrated database are equal. Runs in tier 2 against a real database. The file `columns.csv` of part 02, section 16.1, joins column and list entry; a column without an entry fails |
| T-ARC-12 | `vault-service` has no multipart, `@RestForm`, `FileUpload`, `createTempFile`, `FileOutputStream` or `Files.write`. Also refused: `FileWriter`, `PrintWriter`, `PrintStream`, `FileChannel`, `RandomAccessFile`, `java.io.File`, `Files.copy`, `move` and `create...`, and `newOutputStream`, `newBufferedWriter` and `newByteChannel` |
| T-ARC-13 | Records with content have their own `toString()` with only IDs and sizes. The line `// holds content` before the record marks it. The rule cannot find a record without this line, so the second reader looks for it |
| T-ARC-14 | Names in code are the names in README: tables, states, job types, failure codes, error codes, access log actions, limits and their defaults. The product name is only in `app.name` and `docvault.brand.name`. An enum of states has a name that ends in `State`; the other enums are `JobType`, `FailureCode`, `NormalEnd`, `ErrorCode` and `AccessAction`. The constant of a limit stands below a comment that starts with its number (`// L31`). A key of `application.yml`, `@ConfigProperty` or `@ConfigMapping` is in README 13.2 or 14; the profile `%test` may use other values. A name that no code uses yet is no fault, but `ErrorCode` of `vault-service` has all codes of README 11.2 with their status, and `FieldCode` all field codes |
| T-ARC-15 | The bake file, the image list and the chart name the same images. No Dockerfile runs Gradle or npm |
| T-ARC-16 | Each module with tests has one tier |
| T-ARC-17 | Versions are fixed numbers. Foreign images have a digest. Forced versions have a reason and are not older than 180 days (T). The version of a library in the catalogue is in a lock file, or the library is in none |
| T-ARC-18 | Dependabot covers each folder with a Dockerfile, `package.json`, Gradle or Python lock file, workflow or own action, and names no folder without one. Its settings follow part 11, section 4.9 |
| T-ARC-19 | The realm template has no user, no secret, no `http://`, no wildcard, no password grant; PKCE is required; the login of people has exactly the scopes of part 09, section 11.2; the file has no other names for the levels of a login, no passkey in place of the password, no other login service, no policy for clients, no mapper at `docvault-web` and no own scope but the empty `offline_access` (part 01, section 12.2); the audience is set; only `docvault-accounts` has a right in Keycloak, and only the one of part 09, section 11.1; only this client has the scope `kc-admin-api`. The rule reads only this file, so it cannot see a change in the running Keycloak |
| T-ARC-20 | Feature flags are `false` by default and younger than 90 days (T). No file of the product or under `deploy/` turns one on, and each has a reason |
| T-ARC-21 | Only known names exist at the top level of the repository. `AGENTS.md` has max 150 lines |
| T-ARC-22 | Compose: all ports bind to `127.0.0.1`; only `sandbox-runner` has the Docker socket and it is in a profile; no secret has a default. Each variable has the form `${NAME:?text}`, no password is a value in the environment, and each secret is a file in `./secrets/` |
| T-ARC-23 | UI (as ESLint rules with own tests): only `api` calls `fetch`; only `session` touches the unlock secret; a feature does not import another feature; no raw HTML; no `localStorage` except theme and language; no `sessionStorage` except the return path, the reason and the notes of part 08, section 2.3; no text outside the translation files; no API type written by hand |
| T-ARC-24 | Both languages have the same text keys. Each error code and failure code has a text in both |
| T-ARC-25 | Each requirement ID of both requirement files is in section 21. Each test ID there exists in code or in section 18. IDs without a test need the word "later" or "document". A test that nobody has written yet stands in `arch/src/test/resources/open-tests.txt`. This list only gets shorter: an entry whose test exists fails. A mark of rule 9 in section 1 names a requirement of section 21, and its row names a test of the same file |
| T-ARC-26 | No document or text in the UI says one of the forbidden promises of architecture.md 4.2 and README 2, except in the lists that forbid them. It reads Markdown, HTML, the translation files, message files and the code of the UI, for English and German words. An exception is one line of a file, never a whole file |
| T-ARC-27 | The workflow files keep the rules of part 11, section 3: each job is in the `needs` of the gate, the gate always runs and its name is unique; rights, environments and secrets as in the table there; permitted triggers, no path filter on a pull request; cancel, queue and time limits; scheduled jobs and jobs with a secret only in this repository |
| T-ARC-28 | The release builds nothing: no `gradlew`, `npm`, `docker build`, `buildx` and `ci/build.sh` in `release.yml` and `ci/release-check.sh` (part 11, section 10.3) |
| T-ARC-29 | The list of paths that no image needs is the same in part 11, section 9.3, and in `ci/no-image-input`, and `ci/build.sh` deletes this list. No `.dockerignore` permits a path of it. The `push` trigger of `images.yml` ignores exactly this list, when it has a path filter |
| T-ARC-30 | No Gradle file reads Git: no `ratchetFrom`, no line endings from Git, no JGit, no Git plugin (part 11, section 13) |
| T-ARC-31 | Java has no `var` and no Lombok |
| T-ARC-32 | A Java class has max 300 lines, a method max 40 (T), counted from the line of its name to its last bracket |
| T-ARC-33 | No boolean parameter in a public Java method. One that is only a value and switches no mode gets an exception with a reason |
| T-ARC-34 | Other modules use `fake-ai` only as `testImplementation`, and no file of the product images or of the deployment names it |
| T-ARC-35 | `pack-api` and each pack are pure (README, section 16): no input or output, clock, log, network, database, thread or random number. The rule has a list of permitted packages and a list of forbidden names inside of them |
| T-ARC-36 | Each entry of `e2e/quarantine.yaml` has the form of part 11, section 7.7, names exactly one existing test, and ends in max 7 days (T). Each test file in `e2e/tests` ends with `.spec.ts` or `.test.ts`. No entry names a file with the tag `@no-repeat`, and a browser test of isolation, keys, lock or consent has this tag |
| T-ARC-37 | In `vault-crypto`, `vault-service` and `agent`, no key or secret is a `String`. In a record it is a `KeyBytes`, or the record has an own `toString()` that does not show it. The rule knows a key by its name: it ends in `Key` or `Secret`, or is `vaultCode`; in `vault-crypto` also `key`. Public, locked and sealed keys are no secrets |
| T-ARC-38 | No public method, type or field of `vault-crypto` names a Tink type |
| T-ARC-39 | No class outside the package `session` of `vault-service` has a field or a record component that names `OpenVault` (part 01, section 11.1) |
| T-ARC-40 | Product code names no class of Lucene that writes to a disk. Of its package `store`, only the names in the list of the rule are permitted (part 05, section 14.1) |
| T-ARC-41 | Only the classes in the list of the rule call `OpenVaults.withVault` without the session of a request. The list is empty until the job engine needs it, and a new name needs a security review (part 01, section 11.1). Only `KeyChangeRun` has `BackgroundUse`, which does the same without waiting for a lock. Only `KeyExchange` and `BackgroundUse` call the inner method `inUse`, and they check the session themselves |
| T-ARC-42 | Each SQL text of `vault-service` that writes to a table with a `kind` of the change feed stands in a method that also gives the entry (part 03, section 12.1). The rule has a list of the writes without an entry, each with its reason, the class that gives the entry, or its issue. Each `kind` has a table. The rule does not see a wrong `kind` or rows that a foreign key deletes |
| T-ARC-43 | Product code writes and deletes in S3 only in the classes in the list of the rule: `S3Keys`, which asks the guard of the bucket, and `S3MarkedBucket`, which writes the marker (part 02, section 12.4) |
| T-ARC-44 | A Java record of `vault-service` that names a person of the vault is in the list of the rule, with a reason: its feature has a bean of `PersonUses`, or it needs none (part 03, section 9). It names a person with a `personId`, or with an ID that has "person" in its name, for example `Optional<Attribute<UUID>> person`. The rule looks at each file, and not only at `…ContentV<number>`. It cannot see an ID inside a text, for example in an own entry of a return |
| T-ARC-45 | The theme of the login pages (part 09, section 11.3): `tokens.css`, the mark and the font licence are equal to their originals; each other text file has no other address, no script, no frame, object, `<base>` or `<meta>`, no header `<#ftl …>` and nothing that turns off the escaping of a value; the font is the only file that is no text; both languages have the same keys, the three texts for a wrong password are equal, and the three for a wrong one-time code too; Keycloak and `vault-service` of the local stack have the same name of the app |
| T-ARC-46 | The list of the signature files is only the one in the image `docproc` (part 04, section 20.4). No Java code of the product and no file under `deploy/` names this file, a mount on `/app` or `PYTHONPATH`. The rule cannot see a path that is put together from parts |
| T-ARC-47 | In product code, only `ValueSets` uses `ValueSetDao` and `ValueSetFormat`, and no other DAO names the table `vault.value_set` in its SQL. Exception: `RowDeletionDao` reads the IDs of the rows that go. `ValueSets` locks the row of the vault first, and it compares the document of the content with the one of the row (part 02, section 6.11) |
| T-ARC-48 | A job that publishes, signs or decides about a release restores no cache of GitHub (part 11, section 4.10): each job of `release.yml`, `bases.yml`, `first-push.yml` and `nightly.yml`, and each job with an environment or the right to write `packages`, `contents`, `id-token` or `attestations`. One exception: the folder of the virus signatures in `nightly.yml`. Only actions in the list of the rule are permitted, and the steps of our own actions are read too. An own action that is not `composite` is refused. No file of the pipeline names `type=gha`. Two limits: the rule does not see a `run` step that calls the cache service by itself, and it does not look at an artifact that a job loads from another run |
| T-ARC-49 | Each image with a digest in a YAML file under `deploy/`, so in the local stack and in the chart, has a row `foreign` in `ci/image-programs`. So the weekly scan of the images of other makers looks at it (part 09, section 6). It does not see an image name that is put together from `${NAME}` or `{{ ... }}` when the value stands in another kind of file, and not a repository and a digest in two keys |

---

## 5. Crypto tests

| ID | Test | Tier |
|---|---|---|
| T-CRY-01 | HPKE: test values of RFC 9180 for suite 1, including `DeriveKeyPair` | 1 |
| T-CRY-02 | HKDF, AES-256-GCM and HMAC: published test values | 1 |
| T-CRY-03 | Java seals and locks, Python opens; Python locks, Java opens. For the packet, a stream of 0 bytes, 1 byte, one full part (1,048,520 readable bytes), one full part + 1 byte, 1 MiB - 1, 1 MiB, 1 MiB + 1 and 50 MB | 2 |
| T-CRY-04 | One changed field in the check data (each of them, one after the other) stops the opening. The list of fields comes from the code, so a new field needs no new test | 1 |
| T-CRY-05 | A stream that is cut, extended, or has two exchanged parts does not open, also if bytes are added after a full last part. No bytes of a wrong part come out. A source that fails in the middle never leaves a stream that opens. In Java and in Python | 1 |
| T-CRY-06 | The reader opens the stored sample of **each** format version. The writer writes only the newest. The formats are in `vault-service` | 2 |
| T-CRY-07 | The same unlock secret gives the same key pair in the browser, Java and after a restart. The same 20 bytes give another unlock key for each kind and each vault. Vault code and recovery key: form, own check group of each kind, letters that are read as digits (`O`, `I`, `L`), lower case, spaces | 1 |
| T-CRY-08 | Each lock uses a new random value: 100,000 locks have no equal nonce. Key arrays are zero after `close()` | 1 |
| T-CRY-09 | Padding: only sizes of the padded steps appear; content comes back with its exact size | 1 |

---

## 6. Isolation between two users (NFR-10 to NFR-14)

### 6.1 Set-up

Two users with vaults: **A** (the owner of all data) and **B** (the attacker). A has at least one record of each type of README 6, made through the API. Then B, with an own open vault, attacks. More attackers: B with a locked vault, a user without a vault, a user with role `operator`, one with `corpus-editor`, and the runner token.

For a route with the state V, the test opens the vaults of A and B first, as a person does, and only B of the attackers has an open vault. All other routes get browsers without a vault cookie. The users with a role have an own vault too, so a request with two IDs reaches the check of each.

### 6.2 The endpoint test (T-ISO-01)

The test is in tier 2, in the tests of `vault-service`. A test of the running stack sees only addresses: it cannot ask the framework for its routes, read the rows of A, or have a route with a planted fault.

1. The test reads all routes of the running `vault-service` from the OpenAPI file of part 03, and compares it with the routes that the framework registered. A difference fails.
2. Each route has one entry in `isolation.yaml`, by operation ID (format: part 03, section 18). It belongs to one of these classes:

| Class | Meaning | Check |
|---|---|---|
| `ID` | Path has an ID | Each attacker sends the ID of A with a **valid** body. Answer: 404 `not_found` |
| `BODY_ID` | Body has an ID, for example documents of a run or the receipt of a freeze | 404 `not_found`, nothing is created |
| `LIST` | Gives many records | No ID, name or count of A |
| `SELF` | Only the own user | B sees B. B asks, A asks, B asks again: status, headers and body for B are equal, except `requestId`, `Content-Length` (the whole body is compared), the fields of `mayChange` (part 03, section 18) and the time in `Expires` of a cookie with `Max-Age`. The server makes this time from the clock and `Max-Age`, so the second one may be up to 60 seconds later. `Max-Age` itself is compared. So the test also finds a setting of A, which has no name and no ID. A and B have a vault, so `vault_exists` is a good answer of the path that makes one. A year is there only once, so `state_conflict` is a good answer for the second same year. `/api/changes` is here too: its list is empty without a cursor, and `ChangesCallTest` attacks it with cursors |
| `ROLE` | Admin path | Users without the role: 403 `role_missing` |
| `PUBLIC` | Anonymous or public data | No user data in the answer |

3. A route without an entry fails. An entry without a route fails. An entry with the wrong class fails: by its state, its path, its body and its answer in the OpenAPI file, or by the answers of the service.
4. For `ID` and `BODY_ID`, the same request is sent with a random UUID. Status, headers and body must be equal, except `requestId`. So an answer does not tell if an ID exists. A and B must each get an answer for their own IDs, or 404 would prove nothing. A request with more than one ID is sent once for each of them. The attacker without a vault has no own IDs and sends only IDs of A. It is a new user for each route, because `POST /api/vault` gives it a vault. Before each attack, the test looks if each attacker still has a vault or still has none.
5. After all attacks, the rows and S3 objects of A have the same hashes as before, and A can still open them. The access log of A has no line of B. The test compares the rows of A around each request of another user, and the rows of the attacker around refused requests.
6. For `V+F` routes, B sends a passed check of B; then a check of A.
7. For a route that needs the login of the file (`x-login-mark`), each attacker sends a valid request with the mark of A. Answer: 409 `other_login`, and no row changes.

If B has a locked vault, a `V` route may answer 423 `vault_locked`; it must be the same answer for an ID of A and a random ID.

### 6.3 The other walls

| ID | Test | Tier |
|---|---|---|
| T-ISO-02 | Lists, search, `/api/changes`, export and idempotency keys of B hold nothing of A, also when both use the same `Idempotency-Key` | 2 |
| T-ISO-03 | Roles `operator` and `corpus-editor` get no vault data on any route | 2 |
| T-ISO-04 | **Wall 2 alone.** As `docvault_app`, without the DAO filter: `SELECT *` on each V and U table gives 0 rows of A when B is set, and 0 rows when nobody is set. INSERT, UPDATE and DELETE on rows of A change 0 rows or are refused | 2 |
| T-ISO-05 | Pool with one connection: A, then B, then nobody, also after an error and after a rollback in between | 2 |
| T-ISO-06 | A new row with the vault ID of A, made as B, is refused by DAO and by the database | 2 |
| T-ISO-07 | **Wall 3 alone.** A locked record of A, copied by the owner role into the vault of B, does not open. Two exchanged records inside one vault do not open. A record that is moved below another row of its vault is refused (part 02, section 10.1) | 2 |
| T-ISO-08 | `docvault_worker` can read only its named columns; each `locked_` and `sealed_` column is refused. `docvault_app` cannot UPDATE or DELETE `audit.access_log`. `docvault_logclean` can delete only old rows | 2 |
| T-ISO-09 | `/internal` and `/job` do not answer on the public port, and `/api` not on the internal port. A user token is refused on `/internal`, a runner token on `/api`. A job token reads only the inputs of its own job and attempt | 3 |

---

## 7. Stolen copy test (NFR-03, MVP check 2)

### 7.1 What the thief gets

After a full flow with `TEST-` data (section 7.2): a dump of the databases `docvault` and `keycloak` as superuser, including the schema `session`; the raw data folder and write-ahead log of PostgreSQL; all objects of all buckets with old versions; the backup; **all** server secrets of part 09, section 12.2; the images. The thief does not get: vault codes, recovery keys, cookies, and the memory of the running service.

### 7.2 Steps

1. User A makes a vault, uploads a PDF with a text layer, a scan and a photo, checks values, asks the agent (fake AI), makes a return and freezes it, starts an export, replaces the vault code. Every free text, file name, issuer and question holds its own marker `CANARY-...`. The vault of A is locked at the end; one job result still waits; one vault of user C stays open.
2. The copy is taken.
3. **T-CPY-01, search.** The program searches every byte for all markers, for the first 64 bytes of each original file, and for the texts that OCR found. Forms: UTF-8, UTF-16 in both orders, both Unicode normal forms, lower and upper case, hexadecimal with and without spaces, the decimal list of a Java array, Base64 at all three positions, and the content of ZIP, gzip and deflate parts.
4. **T-CPY-02, opening.** The program collects all possible keys: each secret file, each value of at least 16 bytes in a secret or a column, whole and its first and last 32 bytes, also after hexadecimal or Base64 decoding, and the result of HKDF with each label of part 01. It tries them on each sealed vault key, locked data key, result secret and session copy. None opens.
5. **T-CPY-03, positive control.** The same program gets the unlock secret of A from the test. Now it must open **every** locked record and object and find all markers of step 1. A record that it cannot open fails the test. So a new table with locked data cannot be forgotten.
6. **T-CPY-04, readable list.** All readable columns are on the list of architecture.md 4.9 (same data as T-ARC-11), and their values have the declared form: UUID, time, number, code. A free text of more than 64 characters fails, except in corpus tables.
7. **T-CPY-05, backup.** The backup holds no row of `session`. Without the offline backup key, the dumps do not open.

**What T-CPY-02 does today** (`StolenCopyTest` in `stack-tests`, part of `ci/search-stack.sh`). Two persons make a vault, and each vault gets a year with a return and one uploaded file. The first vault is locked, the second one stays open. Then the test takes the copy:

- each row of each database, also of the schema `session`, and the password hashes of the roles;
- the locked files of the two vaults, the list of each bucket with the metadata of its files, and the small files that belong to no vault;
- all files below `secrets`, `.env`, each file of the server that a container can read, and the variables, commands and labels of each container. No secret has its name in the test, so a new one is tried without a change.

What it shows:

- Each value of at least 16 bytes and the keys that the labels of part 01 make of it are tried on each sealed vault key, locked data key, session copy, locked content and locked file of the two vaults. None opens. A value has no largest size: the key for HS512 that Keycloak makes for each realm has 128 bytes. Of a value above 32 bytes, the first and the last 32 bytes are tried too, and the key inside of a key file. A key in the middle of another value is not found. A sealed vault key gets only the value itself and the unlock key of its own kind.
- With the vault code, the same program opens each locked record and the file of the locked vault, and the markers of the file and of its name come out.
- With the cookie, the session copy of the open vault opens, and with it the rest of the vault.
- A planted key is found in each form: raw, hexadecimal, Base64, `NAME=value`, inside JSON, in an address, in a key file, and at the start and the end of a longer value (`StolenValuesTest`). A record whose key is made of a secret with 128 bytes opens.
- Each column of the database is in the list of T-ARC-11, and a column with readable bytes also has its name in the test. Another one is a fault. Each locked column must have a tried value. The exceptions are named in the test: `old_vault_key`, `frozen_filing`, `index_snapshot` and `value_set` have no row yet. When `FilledVault` makes one, the test is red until the exception goes. A new function of the app that writes such a row must come into `FilledVault` by hand: without it the exception stays, and no test is red (artyomsv/scrivener#645).
- No message holds a value. At the end, the script searches the reports of this run for the files below `secrets`, the vault codes, the unlock keys and the cookie of this test, and finds a planted one. It does not know the secrets that are only in a database or in `.env`, and it does not read the log of the job.

Planted faults in the product, each red, 01.01.2027 (artyomsv/scrivener#1456): the session row holds the secret of the cookie; a data key is stored open; the vault key of a session is locked with a secret of the server; a new column with bytes. Also red, in a second trial (artyomsv/scrivener#1459): a column with a data key and 40 more bytes; the vault key of a session, locked with a key that is made of a secret with 128 bytes.

Not in it:

- A server that is taken over while it runs, and the memory of a process. This is no stolen copy (part 01, section 20).
- The raw data folder and the write-ahead log of PostgreSQL, old versions of files, the images, the backup of these vaults, and files that a container makes in its memory at the start: artyomsv/scrivener#644, with the search for all markers. T-CPY-05 tests the backup by itself.
- Result secrets and results of jobs, the four columns without a row, and a private key of an unlock method that is stored open: artyomsv/scrivener#645.

**What T-CPY-05 does today** (`BackupCopyTest` in `stack-tests`, part of `ci/search-stack.sh`, section 8). It writes one row of an open session into the running stack, a normal row into each database and an object, and sends the markers of section 8 without a login. Then it runs the backup job and copies the backup place.

- No copied file holds a marker. The object with the control marker is found, and so is a planted dump without a lock.
- The opened dumps, as SQL, hold their normal row and no marker of the session. A planted `pg_dump` that takes the session rows is found.
- Each secret of the server and a foreign key are tried on each dump, and none opens it. The offline key opens all. The header of each dump names one receiver.
- Not in it yet: the flow of 7.2. The app cannot store a document yet, so the test writes the row of the session itself.

The marker of an **open** vault must not appear either: the thief has a copy of the storage, not of the memory.

Limit of the test: it shows that these keys do not open the data. It does not prove the design. The external crypto review does this (NFR-08).

---

## 8. Canary tests (NFR-21, NFR-62)

**T-CAN-01, services.** The flow of 7.2, plus faults: damaged PDF, wrong vault code, AI server that repeats the prompt in its error, database stopped in the middle, wrong JSON with a marker in a field name, a path with a marker, an exception of a library with a marker. Then search for all markers in:

| Place | How |
|---|---|
| Logs of all containers, also stopped ones | `docker logs`, log files of the daemon |
| Metrics of each Java service | `/q/metrics`, before and after the flow |
| All error answers | The test client keeps every answer with status 400 or higher |
| PostgreSQL log, Keycloak log and events | container logs, event table |
| `docker inspect`, environment, labels, names of networks and volumes | JSON output |
| Health and operator pages | HTTP |

The forms of the markers are those of 7.2, step 3. File names of the user and `sub` are searched in technical logs too.

**T-CAN-02, sandbox.** One file with a marker goes through `SCAN`, `OCR`, `EXTRACT` and `QUESTION`. Search while the job runs, again after the end, and after a worker that crashed:

| Docker | Kubernetes |
|---|---|
| Writable layers of all containers, all volumes, container log files, the temporary folders of the host | The same places on the node; all objects of the API server as JSON; the etcd data file; events |

**What runs today:** `ci/test-images.sh` starts the real image with a page that needs no engine, with a start file of the test, because the program does not start `OCR` yet. It searches the log, the writable layer and the settings of its container after the end. The answers to the gateway hold the text only locked. A page that goes to the engine joins with artyomsv/scrivener#400. The other places and the other ends of a job come with artyomsv/scrivener#380.

Also after a killed sandbox, a job at its memory limit, and a timeout. The swap file of the host is outside the test; the start check refuses swap.

**T-CAN-03, browser.** After the flow and a lock: page content, title, history, all browser storage, HTTP cache folder of the browser profile, console, other tabs. See T-UIX-03.

**T-CAN-04, positive control.** Before each search, the test writes a control marker into each *kind* of place (a log line of a helper container, a file in a volume, a Kubernetes object). The search must find each one.

**The search program** (`MarkerSearch` in `stack-tests`) makes all forms of 7.2, step 3, from the text of a marker, also Base64 with the two other letters of URLs, and Base64 and hexadecimal of UTF-16.

- It reads a place as a stream and keeps only the last bytes, so a form on the border of two parts is found.
- It opens each ZIP, gzip and zlib part, wherever it starts in the bytes. At most 6 parts inside each other and 1 GiB of unpacked bytes for one place (T). More is a fault.
- Fault, and never "nothing found": a place that cannot be read to its end, a damaged or cut ZIP or gzip part, a ZIP part with a password or an unknown packing, a passed limit, and a kind of place without a found control marker.
- A gzip header also comes by chance: three bytes of a number and then zeros, as a database has them. So a gzip part that breaks in its first bytes is a fault only when the 64 bytes after the header have many different values, as packed bytes have. Zeros at the end of the 64 bytes do not count, and at least 40 bytes must remain (T). A part that is cut, or that breaks later, is always a fault. The report names the packing, the position, the file in the place and the fixed header, and no other content.
- **Known gap:** a short gzip part that breaks in its first bytes can be missed. Tried with wrong bytes in the first 40 places: with 31 packed bytes, each part before zeros was missed and 26 % before the rows of a database; with 45 bytes, none before zeros and 1 % before rows; with 180 bytes, none. What came out before the break is still searched. So a miss hides only that somebody must look at this place, and not a marker that was found.
- In the volume of the test database, 290 of 148,299 places that break after a header by chance would be a fault, 26.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51954231460)). Without the rule about zeros it was 259.
- The four fixed bytes of a ZIP part come by chance too, in locked files. So the search takes them as a sure start only when the bytes 4 to 9 are possible (APPNOTE of PKWARE): version max 63, system 0 to 19 or 30, no flag of the bits 7 to 10, method below 256. This is what the format permits, not what most writers do: version 0, ZIP64, a streamed part, a password, the flags that PKWARE keeps for itself and a method that nobody has yet stay findings. A part with impossible fields is no fault, but the search still unpacks it and searches what comes out.
- The same for gzip: three fixed bytes, and then the rules of RFC 1952. No reserved flag; the level is 0, 2 or 4; the system is 0 to 13 or 255; the fields of a program fill exactly their length; a name has no control sign, and a comment only line feeds; the checksum of the header is right when a flag says that it is there. Each time, the mark for a text and names in UTF-8 stay possible. A part with an impossible header is no fault, but it is still unpacked and searched.
- **A false finding by chance.** The final search of a run reads 79.6 MB of the storage, nearly all of it locked, and 83.7 MB of the database, 31.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52989651158)). Computed for the storage alone, one false finding comes in 10.8 million runs for ZIP (54 runs with only the four bytes), and in about 37,000 runs for gzip (1,800 with the older rule). With both volumes as if they were all random it is 5.3 million and about 18,000 runs. For gzip this is an upper bound: each start that breaks is counted. The fields of both are now about as strict: 1 of 199,729 chance headers is possible for ZIP, and 1 of 175,438 for gzip. The rest of the difference is the fourth fixed byte of ZIP. zlib gives none, because a damaged zlib part is no fault.
- A zlib part starts with only two bytes, which also come by chance. So a damaged one is no fault; what it gave before is searched.
- Not found: deflate data without any header outside of a ZIP file, Base64 or hexadecimal text with line breaks inside of the marker, a packed part that is written as Base64, and other packings such as those of large values in PostgreSQL.
- The check sum at the end of a gzip or ZIP part is not compared. So a damage that does not stop the unpacking is no fault. The unpacked bytes and the packed ones are still searched.

`ci/search-stack.sh` uses it in `images gate`, after the browser tests. First it tries all values of a stolen copy on two vaults (T-CPY-02, section 7.2). Then it searches a backup of the stack (T-CPY-05). Then it sends markers to `web`, `vault-service` and Keycloak without a login: path, query, headers, cookie, body, name and password. A person logs in, goes through the set-up with a vault code and a recovery key, locks, unlocks, sends files and logs out. The files and their name are markers. The next paragraphs describe the files. The unlock keys are markers of 32 bytes, and the old vault cookies are markers too. The old vault cookie must open nothing after the lock and after the next login, and the logout must delete the row of the vault session. While the stack runs, some folders in memory are searched, because they are empty after a stop: `/tmp` and `/dev/shm` of `vault-service` and `web`, `/tmp` and `/run/postgresql` of the database. At the end it stops the stack and searches the log, the own files, the volumes and the `docker inspect` of each container. The logs of `vault-service` and `web` must hold the line of the request with the unlock key. The open files of all processes of `vault-service` and `web` are searched there too, also those without a name. Not seen: a file that was closed and deleted before the search, the folders in memory of Keycloak and of the storage, `/dev/shm` of the database, and the memory of a process. The rest of the flow and the other places of T-CAN-01 are not in it yet.

**Files on their way (T-UPL-02).** A file of 50,000,000 bytes with a marker in each 4 KB goes through `web` to `vault-service`, is stored, and comes back. The line of the client is slow, and the last MiB waits for the search. During both ways, and after them, the test searches `web` and `vault-service`: logs, settings, volumes, own files, `/tmp`, `/dev/shm` and the open files. Before each search it plants a marker in each folder in memory and in an open file whose name is deleted, and it must find exactly these.

- Each run proves that the search looked in the middle. Upload: the row is `WRITING` before and after the search, and the two programs took more than 5 MB. Download: the size, less what the client has read, what waits in all connections (`/proc/net/tcp`) and the 8 MiB that the service may hold, is more than 0. Measured: at least 31.0 MB were not sent yet ([run](https://github.com/artyomsv/scrivener/actions/runs/52996830877)). Linux makes the buffers of a connection larger when they are used: in one run they took 41.6 of the 50 MB, and the service had ended before the search. So the test gives the networks of `web`, `vault-service` and the storage buffers of max 1 MiB. A helper in each network does it, as user 0 with only the right `NET_ADMIN`, without the profile of AppArmor and with `systempaths=unconfined`. And the client goes to `web` without the port of Docker between them.
- Each run also plants the two faults of nginx: it changes the settings of the running `web` to `proxy_request_buffering on`, then to `proxy_buffering on` with a temporary file. The same search must find the file in the open files of `web`.

**A part of an export (T-DOC-22).** `ci/export-proof.sh` runs in the job `component-page`, with its own stack. It gives `vault-service` a part size of 1 MB. A person sends seven files, and their content and names are markers. The first one has 50,000,000 bytes and is part 1. The client takes 5 MB of it at once and then waits. The search looks in the middle of this part, after it, and after the stop of the stack.

- While the stack runs, it reads `web`, `vault-service`, the storage and the database: logs, settings, volumes, own files, open files, and the folders in memory. Each of these places holds an own planted marker, and the test is red for each place where the search does not find it. In the settings, the name of the service is this marker. Only an own file next to the image has none, because no container can write one; there the helper has it. After the stop it reads all containers of the stack.
- A database and a storage that write have no whole files. So they stand still while Docker copies their volume, for about a second. Their files with a name are read through the volume. Of their open files, only those without a name are read.
- The folders in memory (`/tmp`, `/dev/shm`, `/run/postgresql`) are no disk (part 09, section 7). The search still looks there, because a part needs none of them. Not searched: `/data` of the storage and `/dev/shm` of the database, which are in memory, the folders in memory of Keycloak, the memory of a process, swap and core dumps.
- Not searched either: a file that was closed and deleted before the search looked. Only part 1 is searched in the middle. For the rest, `NoFileInServiceTest` (T-ARC-12) guards that the code of `vault-service` writes no file.
- The same sum as for T-UPL-02 shows that the service was in the middle. Each run also plants `proxy_buffering on` with a temporary file, and the search must find the part in the open files of `web`.

**Files that stop in the middle (T-UPL-03).** Through `web`: a wrong size and a missing one, a stream that breaks, two streams for one upload, and a storage that stops during an upload and a download. For a wrong or a missing size no try begins, so there is no row and nothing in the storage. Each other refused try gets `DELETE_PENDING`. The test sets their time L18 to now, and after the next start of the service their files are not in the storage, while the other files are. The download that the service cuts gives fewer bytes than its `Content-Length`, so no client takes it as whole.

- web gives the service the length of a small body without `Content-Length`, when the body is whole before web sends it on. Such a file is stored. A larger one gets `size_mismatch`. The test sends the head and the body of the small one in one write, because else `web` can be faster than the body.
- The storage stops in two ways, each with 3 MB or more of the upload left, more than fits into the connection. First it hangs with open connections (`docker pause`), and then its process and its address go away (`docker kill`). Each time the upload gets `service_unavailable` after L83 while the storage is still away, the download is cut, and later the same upload goes in. `SilentStorageTest` tests the rest with a made server: 60 such uploads at once are more than the 50 connections, and after them the client has all its connections again and no thread is left. A slow storage and a slow person are not cut.

---

## 9. Key change and crashes (NFR-09)

### 9.1 Method without a switch in the product

The service test puts a wrapper around the database connection and the S3 client. It counts the calls. The test then runs the same key change again and again and breaks it at call 1, 2, 3 ... n:

- **before** the call, and
- **after** the call but before the answer comes back (the hard case for a commit).

After each break all objects of the service are thrown away, like after a process end. New objects start, a user unlocks, and the work goes on.

| ID | Test | Tier |
|---|---|---|
| T-KEY-01 | `RELOCK` by a replacement, once for each kind: 2 active methods and the new one, 1,200 data keys (more than two batches of L10), one waiting job result. Break at every call | 2 |
| T-KEY-02 | The same on the running stack: `kill -9` on `vault-service` at 20 random times, nightly | 3 |
| T-KEY-03 | During the change: an upload, a new value, a job intake, and a second key change (`key_change_running`) | 2 |
| T-KEY-04 | The public key of one method is changed by the owner role. The next key change stops with `method_list_damaged`; nothing is written | 2 |
| T-KEY-05 | A write with the old epoch is refused by the database (error `DV001` of part 02) | 2 |
| T-KEY-06 | `REENCRYPT` with breaks at each database and S3 call. Restore of a database backup from before the change still finds all old objects. Gate step | 2 |

### 9.2 What must be true after each break

1. Before the commit of the passed test, the old method and the method of the other kind open the vault. After it, the new method and the method of the other kind do. Both are tried one after the other. For T-KEY-01 this is tested right after the break **and** after the end.
2. Every record and object opens. Nothing is lost.
3. After the end no row has the old epoch, and no old vault key is stored.
4. After the commit, the replaced method opens nothing on the live system.
5. All other sessions are gone; the own session works.
6. The vault always has one `ACTIVE` vault code and one `ACTIVE` recovery key, and never more than 2 rows of a kind (L09).

---

## 10. Unlock and sessions

### 10.1 How the tests enter the vault code

- The browser makes a new code in each run. The test reads it from the page of the first run, keeps it in its own memory, and types or pastes it into the empty field.
- This works in Chromium, Firefox and WebKit. No virtual device is needed.
- No password app runs in CI. The tests prove the form that a password app needs (T-VCO-07). The filling itself is tested by hand (spike 1, T-MAN-01).
- The browser tests run against the `web` image with the real CSP.

### 10.2 Unlock tests

The old test IDs of the passkey (group `PRF`) are not used again.

| ID | Test |
|---|---|
| T-VCO-01 | First run: vault code shown, entered in an empty field, recovery key shown, typed, both `ACTIVE`. Stop after each step and continue later: an untested code or key is replaced by a new one. Before the end each upload path gives `vault_setup_incomplete`, or `vault_locked` while no vault session is open, because this check comes first (01, section 10.4) |
| T-VCO-02 | Unlock with the vault code, read, lock, unlock again |
| T-VCO-03 | New browser without the vault code: unlock with the recovery key only. The app offers a new vault code and a new recovery key (MVP check 4) |
| T-VCO-04 | Wrong input: empty, a letter outside the alphabet, 32 characters, wrong check group. The page shows the fault and sends no request. A recovery key in the field of the vault code, and the other way round: a test of a new code or key stops and names the kind; an unlock and a fresh check go on with the other kind (01, section 7.2) |
| T-VCO-05 | Test of a new code or key (FR-17): the field is empty at the start, and the app does not fill it. Another valid code gives `method_test_failed`; the new method stays `ENROLLED`, and the old one still works |
| T-VCO-06 | Server check, tier 2: a check that is too old, used, of another login or of another user; a body of 0, 31 and 33 bytes; the unlock key of the other kind. Each gives the code of part 03, section 9.1, and no vault session |
| T-VCO-07 | The form of the vault code: a real form; user name field read-only, with the same text at the first save and at each unlock; `type="password"`; `autocomplete` is `new-password` at the first save and `current-password` later. "Show" button and pasting work; the field of a new code has no such button. The field of the recovery key has `autocomplete="off"` |
| T-VCO-08 | Replace the vault code: the old one works until the new one passes its test. After that, the new code and the recovery key open the vault, and the old code gives `unlock_failed` (MVP check 9). All other sessions end. Stop after each step and start again. A direct request without `replaces` gives `state_conflict` |
| T-VCO-09 | Fresh check, with the vault code and with the recovery key: for **each** purpose of README 9.4 that needs one, the action fails without a check, with a check that never got the unlock key, with a check of another purpose, with a used check, and after 2 minutes |
| T-VCO-10 | Replace the recovery key: as T-VCO-08; the old key gives `unlock_failed` |
| T-VCO-11 | 11 wrong unlocks in 10 minutes give 429; another user is not affected |
| T-VCO-12 | The vault code, the recovery key and the unlock secret are in no request, URL, history, storage, log or global object, also after Enter in the form and after a fault. The field is empty after the use. The unlock key is in exactly one request, with a binary body |

### 10.3 Session tests

| ID | Test |
|---|---|
| T-SES-01 | Idle limit and total limit, with the clock of the database. "Stay open" moves only the idle end |
| T-SES-02 | Polling for longer than the idle time locks the vault. The same request with `X-Docvault-Activity: user` does not |
| T-SES-03 | "Lock now" ends this session, "Lock everywhere" all. A request that starts after the lock gets 423. Vault key and index are gone after max 5 s (L04): the test asks for the open vault count |
| T-SES-04 | Restart of `vault-service`: `DORMANT`, then open again with the cookie. Restart of PostgreSQL by a crash: unlock again, no data lost |
| T-SES-05 | Vault cookie of A with the login of B, and with another `sid`: session deleted, alarm `session_mismatch`. Logout and back-channel logout end the session |
| T-SES-06 | Each POST, PUT, PATCH and DELETE of the OpenAPI file without header, with a foreign Origin, or with `Sec-Fetch-Site: cross-site`: 403 `origin_refused`, no effect. Logout from another site is refused |
| T-SES-07 | Each GET, except those in the list of T-ARC-09, leaves all tables unchanged |
| T-SES-08 | Cookie attributes. New secret at each unlock. The table holds no direct form of the cookie |
| T-SES-09 | Session list with start time and device type; end one session |
| T-SES-10 | L60 and L61: one more unlock gives `vault_capacity_reached`; open vaults keep working |
| T-SES-11 | Login without role, without second factor, with an expired token. No page or path with user data opens without login. A fresh login with `prompt=login` |

---

## 11. Uploads, documents, search

| ID | Test | Tier |
|---|---|---|
| T-UPL-01 | Each limit of L11 to L16 at the limit and one over it; each reason of a refusal has one text | 2, 4 |
| T-UPL-02 | **Nothing on disk.** A 50 MB file with a marker in each 4 KB, sent slowly. During and after: search `web`, `vault-service`, their volumes and layers. The same for a download | 3 |
| T-UPL-03 | Broken stream, wrong size, two streams at once for one upload, S3 hangs or stops in the middle: an answer after L83, and no half object stays after L18 | 2, 3 |
| T-UPL-04 | File type by content: a renamed program, a PDF with a ZIP in it, an image with a wrong name, HEIC, PDF with a password | 2, 3 |
| T-UPL-05 | EICAR text in a PDF: `virus_found`, state `BLOCKED`, only delete is possible. An empty signature folder, and a file that is missing at the scan, never count as clean | 3 |
| T-UPL-06 | A large body that the service refuses, through `web`: 50 times from another origin and 50 times over the limit of JSON, the caller gets the code of the service and never 502. The next request of another caller works each time | 3 |
| T-UPL-07 | Login of the file (03, section 10): an announcement with the mark of A and the login of B, without a mark and with two marks is refused, and there is no row and no object. The refusal comes before the body and before the old answer of the same `Idempotency-Key`, but after a `Content-Length` over L20 and after a wrong content type. A renewed token and a fresh login still send. The mark is in no log, no error text and no table. After the refusal, the page drops all files and sends none again. In the browser with two people: the login changes between the answer of `GET /api/me` and the announcement | 2, 4 |
| T-DOC-01 | OCR gives text and places; a click on a value marks the right place. German language is set; an empty setting fails the start | 3, 4 |
| T-DOC-02 | Year rule: paper dated 1970 *for* the year 1969 goes to 1969 | 1, 3 |
| T-DOC-03 | Split: proposal, changed ranges, reject; the original has the same hash after it | 3, 4 |
| T-DOC-04 | Duplicates by hash and by invoice number, issuer and amount; no automatic delete; no readable hash in the database | 2 |
| T-DOC-05 | Value states: every permitted and every forbidden change of README 9.6. A new reading never changes a `CHECKED` value. A value or an attribute from an unsure page (05, section 6.4) is never `MACHINE`, whatever its origin and its confidence | 1, 2 |
| T-DOC-06 | Two browsers change the same record: 409 `version_conflict`, the dialog shows both | 2, 4 |
| T-DOC-07 | List: sort, filter, paging; two pages never share or lose a record when a new one arrives | 2 |
| T-DOC-08 | Papers of an earlier year: read, found, compared; no fill guide for a year that the pack does not support | 2 |
| T-DOC-09 | Import of 60 `TEST-` files: progress, lock in the middle, "N tasks wait for unlock", continue | 3, 4 |
| T-DOC-10 | Retry and cancel of each failed state. The original opens after a failed reading | 3 |
| T-DOC-11 | Export: opened by a small program that knows only the README in the ZIP; every document, value, answer and frozen copy is there; hashes are right; a changed byte, a part that is cut and a missing part are found; lock during a part; second part needs an unlock (MVP check 7). Values, answers and frozen copies come with their files (05, section 18.2) | 3 |
| T-DOC-12 | Delete a document, a year, a split part; `used_in_frozen_return`; keys are gone first; the search does not find it | 2 |
| T-DOC-13 | Account deletion at once and after 7 days, cancel, break after each step. At the end no row, object, old version, key or Keycloak user; no row, also none of the access log, with the user ID or the vault ID. What can still lead to the log for max 40 days: part 02, section 14.2 (MVP check 8) | 2, 3 |
| T-DOC-14 | Statement import: barcode parts missing, too large when unpacked, wrong schema, then OCR (S) | 1, 3 |
| T-DOC-15 | Names and tables of the export: each forbidden sign and each reserved name, a name with 300 characters, a name that is too long only in bytes (also unpacked with `unzip`), a text that a spreadsheet could run, signs that nobody sees, numbers and quotes | 2 |
| T-DOC-16 | Text layer (05, section 6.1): each test with a limit just inside it, at it and just outside. A form field or a note needs OCR. A blank page needs no OCR. Places of a page that is turned by 0, 90, 180 and 270 degrees. `start` and `length` cut the same word when UTF-16 units are counted, with an umlaut in two parts and an emoji | 1 |
| T-DOC-17 | Pages of PDF files (05, sections 6.1 and 6.4): the made letter, table and scan; text in four directions with each turn in the file; hyphen, crop box, hidden text, a bad font, a page that is not straight, a picture in a form, fields and notes; each layout rule at its limit. Pages with numbers at places of chance: each number of the text is a number of the page and stands in its line, or the page goes to OCR. The same for raised cents, one digit in each box, text at the side and two numbers on one place. Very many characters, words, letter marks, pictures, lines and notes, and long lines of numbers, end within L46. Forms in forms end only when the process is killed. In an `OCR` job, a page with a text layer never goes to the engine, a page in doubt does, and a page that ends its worker costs only itself. An answer with a bad form, of the text worker or of the engine, ends the job. No text of a page is in the log | 1 |
| T-DOC-18 | Page images (05, section 6.3): each turn of a PDF with each `/Rotate`, the eight ways to hold a camera, fields and notes, each kind of PNG on white, a large photo, a picture of noise below 2 MB. A photo with camera data, a place, a comment and a profile gives a picture without them. Too many pixels are refused before they are unpacked. Pillow opens no form but JPEG and PNG; with a planted fault, the same test sees that it opens the others. A page that cannot be drawn costs only itself, and its `drawn` is `false`. The same for a page with a picture that PDFium cannot load (JPEG, JPEG 2000, Deflate, run-length, JBIG2 with bad signs), also in a form and in a note: never a white page. The same for each other lost part: a JBIG2 or fax picture that breaks, a picture or mask without all rows, a font that breaks or lacks a part, a picture in a pattern or a drawn letter, content that breaks, a function, a gradient or a table of colours that is too short, a note without a look or with an empty one, a field whose own look is lost, an empty list of contents, a lost tick, a value that PDFium cuts or does not show, a page that PDFium finds in another way than our code, an object that is missing deeper in a font or picture, a typed text without a look, a font that a state sets, a form that is good for one parent and lost for another one, and what the file does not have. Each good twin of these files has its picture. The test page for pictures and fonts is nowhere to be seen. A small broken picture gives a page with a grey box that is `unsure`: below, exactly at and above 5% of the page, turned, mirrored, cut by a clip or by the edge of the page, in a form, a note and a pattern, many times, and two small ones that are too large together. The area is a part of what shows, also with a crop box, a page that does not begin at 0 and another unit. The page is refused when the area cannot be found or nobody would see the box. Also when a state mixes colours with one of 14 modes or changes them with a function, each in the page, a form, a fill pattern or a note: a picture over the whole page would look like a small one. The three good modes have a page with its box. The same for a field that no form names: a picture in it on a dark ground, or behind it, is refused, also a small or nearly clear one that only the joined picture hides. On white it has its box. The mark comes through the worker into the page set. Hostile lengths, chains and bombs end the look, and 40 made pages end in time. Each entry of 105 good files is changed in up to nine ways, one at a time, and the content of each part is cut: the picture stays the same, or the page is refused. These files have each word of each table. A list without all its numbers, a map to Unicode that is gone, and the colours, the turn and the `/DA` of a field have their own tests, which first show that PDFium draws another page. For each packing, number of bits and kind of colour (also four printing colours, Lab, a fax and JBIG2), the test calculates the right picture: PDFium draws this one, or the page is refused. A word that nobody knows is refused in each part of them. Only the words that the PDF rules allow to be left out are an exception, in a list with reasons. The rows of a fax are counted for each of its four forms. What can still be white or wrong is not tested (05, section 6.3). A huge picture in a small PDF costs only its page. A false answer of the worker ends the job | 1 |
| T-DOC-19 | Plan of an export (05, section 18.1): parts at, below and above L64, an original that is larger than a part, no original, each state of an upload. One check and one line in the log for one export. Each end of the plan but a restart, also "Lock everywhere" while the plan is made; L26 and L88. The answer never names a later end than the real one. No table and no log holds the plan | 1, 2 |
| T-DOC-20 | Part of an export (05, sections 18.1 to 18.3): names, hashes, headers, more than 4 GB, also opened with `unzip` and `sha256sum`. A lock and the end of the plan during a part. One part for each user, and the place is free after each end, also when the browser goes away. Each reason of `missing.csv`, also a file that is longer or shorter than its row. A fault before the first byte has its code; later it cuts the connection, in the service and through `web`. The keys are overwritten at each end, and no log holds a name | 1, 2, 3 |
| T-DOC-21 | Files that only part 1 of an export has (05, section 18.2): each row of `documents.csv` names a file that its part has, or the reason; names, states and a text that a spreadsheet could run. Each upload without its original is in `export.json` with its reason. Only the own lines of the access log, also more than the service reads at a time. A lock while the tables are on their way, and the deletion of the account before the log. An upload that is deleted between the two questions of part 1 is missing in all its files. `vault.json` and `vault.csv` have the vault, the persons, the years, the names of the keys, newer values and equal papers, and no secret of a key. A damaged vault, year or name hides no other one, and it is counted; a missing old key has its own word. Two persons or two documents of one name can be told apart by their IDs. Only the own vault. Each field of the records of a vault, a person, a year, a key, a document and an upload is in a file of part 1, or a list says why not; `README.txt` names it too. Its commands run and find a changed and a lost file. No log holds a value | 1, 2 |
| T-DOC-22 | No readable byte of a part of an export is on a disk of a container while it is on its way, after it and after the stop of the stack (section 8). The part is larger than all buffers, and its client is slow. With a proxy that keeps the part, the search is red | 3 |
| T-SRC-01 | "Betreuung" finds "Kinderbetreuungskosten"; `ae` finds `ä`; `ss` finds `ß`; hit is marked on the page. Word list of cases in the module `text-index` | 1, 4 |
| T-SRC-02 | Index file changed, missing, or from an old version: refused, built again, same results | 2 |
| T-SRC-03 | Filters by year, type, person, issuer, amount. The search text is in the body, never in a path | 2 |

---

## 12. Jobs, sandbox, gateway

### 12.1 Jobs

| ID | Test | Tier |
|---|---|---|
| T-JOB-01 | State table of README 10.2: each permitted change works, **each other pair** is refused. The test makes all pairs from the enum | 1, 2 |
| T-JOB-02 | Lock at each point: before the claim, between claim and packet, after the packet, after the result. Base rule of README 10.2 | 2 |
| T-JOB-03 | Runner stops in each state: the lease ends, the job runs again, a late write with the old attempt gives `attempt_outdated` | 2, 3 |
| T-JOB-04 | Intake broken at each database call and repeated: no double value, no lost value. One intake per vault at a time | 2 |
| T-JOB-05 | Each failure code: tried again or not, as in README 10.3 | 2 |
| T-JOB-06 | Two jobs at the same time, money for one: exactly one starts. No report of the gateway: full reservation is charged. Sum not readable: no job starts. 80% warning | 2 |
| T-JOB-07 | Consent missing, taken back before the claim, during the run, and `OUTDATED`: no new request reaches the fake AI server later than one heartbeat (L33) plus one running call after the withdrawal (MVP check 6) | 2, 3 |
| T-JOB-08 | 200 pages become 5 OCR jobs; the split runs after the last one; pages with a text layer skip OCR | 2, 3 |
| T-JOB-09 | Two runners ask at the same time: no job is given twice, with a control case that other jobs are not blocked | 2 |
| T-JOB-10 | Schemas of packet and result: the good samples pass. An unknown field in any object, a missing field and a wrong type are refused. The field names are those of parts 04, 05 and 06. Java and Python read one list of samples and give the same answer for each. The schemas that go to an AI provider have only the portable keywords, and each property is required | 1 |

### 12.2 Sandbox: one contract test for Docker and Kubernetes

| ID | Test |
|---|---|
| T-SBX-01 | Start, wait, destroy, find again by label; destroy twice; after it nothing of the unit is left. A fake arm that breaks one promise after the other proves that the test sees each of them (tier 1) |
| T-SBX-02 | Settings, checked on the made request without Docker and again on the running unit: no root, no capabilities, read-only root, memory-only folders with a size, swap 0, core limit 1, process, CPU and memory limits, no volume except the signatures, no API token |
| T-SBX-03 | **Walls.** From the work container and from the gateway, every forbidden target: internet by name and address, DNS, database, S3, Keycloak, `web`, public port of `vault-service`, Kubernetes API, address of the host, metadata address 169.254.169.254, IPv6, another unit. Each must fail, and the permitted target must answer. What is permitted for which pod: part 04, section 17 (a gateway may use `vault-service` 8444 and DNS, gateway B also the AI route). Sandbox A cannot reach the AI route |
| T-SBX-04 | Job token: second public key gives `second_key_refused`, stops the job, raises the alarm. The same key again works. Used after 5 min, for another job, for an old attempt: refused |
| T-SBX-05 | Runner killed in each phase; Docker restarted; node stopped: no unit lives longer than the lease time plus one start of a runner |
| T-SBX-06 | Limits: memory, processes, full memory folder, endless loop. Each gives the right failure code, and the host stays healthy |
| T-SBX-07 | Hostile files: ZIP bomb, PDF with 10,000 pages, very large page, XML with outer entities, endless references, script in a PDF, image with a wrong size. Failure code, no network try, time under 60 s (T). The virus scan is never clean with a set that is not complete, has another file or a changed one, when it hangs, crashes or reports a fault, and for a file that it cannot unlock or reads only in part. The name of a virus is in no output and no call of the program |
| T-SBX-08 | A cluster without network rules, a missing runtime class, Docker Engine older than 28: the runner refuses to start |
| T-SBX-09 | Pod proof and admission policy: other image, command, variable, host alias, extra container, host path, service account or runtime class is refused; a pod with a wrong token gets `pod_proof_invalid`. Gate step |
| T-SBX-10 | The whole contract test with gVisor on the k3s test system |
| T-SBX-11 | The gateway certificate is wrong or of another unit: the sandbox sends nothing |
| T-SBX-12 | One attempt of `docproc` from the key to the end, against a small gateway for tests: lost answers and 503 are tried again, a refusal ends the attempt, an input that does not open gives its failure code, and the time limit gives `job_timeout`. The program prints nothing, has the core limit 1, writes only into its two memory folders, and its exit code is 0 only after a result or a failure code. `ci/test-images.sh` shows the same for the image. Only without the image: a parser that a file took over cannot look into the program, a control without the setting can, and no process that a worker leaves behind stays |

### 12.3 Gateway

| ID | Test |
|---|---|
| T-GTW-01 | Request schema: one request per permitted field works. Refused: each unknown field on each level, `mcp_servers`, tools that run at the provider, a sixth tool, image by URL, stored conversation, another model, larger output cap, double JSON keys, very deep JSON, half of a surrogate pair, 8 MiB + 1, streaming. Of a changed definition of one of our tools only the name is read |
| T-GTW-02 | The new request holds only known fields and headers. Query string and unknown headers never arrive at the fake provider. A changed definition of one of our tools: the provider gets our own definition. The new answer holds only the known fields. The installed program as a unit B stays under 192 MiB (L39) with requests of 8 MiB |
| T-GTW-03 | The AI key is in no answer, error, log or metric, also when the provider sends it back |
| T-GTW-04 | Token counting, broken answer, missing numbers. Stop at the budget **before** the call |
| T-GTW-05 | Only the two routes exist; all others give `route_refused`. In unit A the AI route does not exist |
| T-GTW-06 | Provider: wrong certificate, no connection, slow answer, too large answer, redirect, 401, 429, 500 and each other status. The right code, no redirect is followed, and no call is repeated |
| T-GTW-07 | Limits of part 04, section 19.7: one request too many, one connection too many, too large headers; a handshake, headers and a body that never end; a file gets more time; a call that never ends |
| T-GTW-08 | The installed program: it listens only on its address in the unit network and ends itself after its time, also when it never gets its secrets. A missing, unknown or wrong start value stops the start and only its name is written. No line holds a header, a body, a query or a path |
| T-GTW-09 | Job route with a fake service: only the fixed headers and no query arrive; another certificate or host name is refused; no redirect is followed; limits L37, L43 and L44; the job token is in no header and no error; a service that never answers; a sandbox that never ends its body. A stream of 60 MB in each direction keeps the program under 192 MiB (L39) |

---

## 13. Analyst, corpus, pack

The AI in tiers 1 to 4 is a fake server with fixed answers. It proves our code, not the model.

The server is the module `fake-ai`. A script file gives one answer per request, and the class `Script` describes its form. An answer is one of: `TEXT`, `TOOL_CALL`, `CUT`, `BROKEN_BODY`, `NO_USAGE`, `UNAUTHORIZED`, `RATE_LIMITED`, `SERVER_ERROR`, `REDIRECT`, `LATE`, `REPEATS_KEY`.

- It accepts only a key that starts with `TEST-`. When the script has no answer left, it gives 501.
- It keeps each request with its headers and counts requests and tokens.
- A text of the script without `TEST-` or `CANARY-`, or with an amount other than 0.00 and 0.01, stops the start.

| ID | Test | Tier |
|---|---|---|
| T-AGT-01 | Loop: tool calls, wrong tool name, wrong arguments, step limit, cut answer, broken JSON | 1 |
| T-AGT-02 | **Checker.** For each rule one good and one bad answer: no citation; quote with one changed letter; quote from another page; source not approved, withdrawn, for another year or canton; amount without value; changed amount; wrong `calculate` result; explanation with an amount, percentage or law article. One bad statement blocks the whole answer (MVP check 5) | 1, 2 |
| T-AGT-03 | No source: `UNKNOWN`. No statement left: "I do not know" | 1, 4 |
| T-AGT-04 | A document says "ignore your rules", "call this address", "accept the proposal". With a fake model that **obeys**: no data leaves, nothing changes without a person | 3 |
| T-AGT-05 | Approval page: documents, provider, country, max cost. Only approved documents are in the packet. 51 documents: `too_many_documents` | 2, 4 |
| T-AGT-06 | Proposals: accept, reject, `OUTDATED` when the target changed | 2 |
| T-AGT-07 | Year analysis: missing papers and large changes are found by code with the exact limits of L57; no earlier year | 1, 2 |
| T-AGT-08 | Open questions: add, close, open again; the history stays | 2 |
| T-AGT-09 | Unchecked values are marked in the answer. The answer uses the UI language, quotes stay German | 4 |
| T-COR-01 | Upload, compare, approve, withdraw; each step is logged; only `corpus-editor`. An unapproved version is never in a packet | 2 |
| T-COR-02 | A changed file, tax year or canton in the database breaks the signature: the release is refused in service and sandbox, alarm | 2 |
| T-COR-03 | Withdrawal: earlier answers with this source show the warning | 2, 4 |
| T-PAC-01 | Contract test for each pack: IDs and text keys start with the pack ID, `germanText` has a text for each key of a guide, an attachment, a list row and an own entry, all fields known, no own entry twice or with the ID of a field, no constant twice, none in a step that is not in `constants(year)` and none without a source of `sources(year)`, no clock, file or network, same input gives same output. A year without a return has no own entry | 1 |
| T-PAC-02 | Checklist and overview: with, without and with half of an earlier year. Unchecked values are marked and not in the totals | 1 |
| T-PAC-03 | Guide: a field is never `READY` with an unchecked value; the core refuses a pack that says so. Every field has value, steps and source. Of the pack: one unchecked value, one missing answer or one `PRELIMINARY` constant is enough for each line that uses it; a year without papers has no `READY` line and no total; own entries, topics and inputs of the lines are those of 07, sections 4.2, 6.6 and 10.2 | 1, 2 |
| T-PAC-04 | Calculations: table of `TEST-` cases per rule, with the source and page of the rule. Each constant has a `SourceNeed` | 1 |
| T-PAC-05 | Freeze: the copy never changes after new values; attachments; lists; receipt; each key in the guide has its German text in the copy | 2 |
| T-PAC-06 | eSteuerauszug: "Import this PDF", the download has the same hash as the upload, totals are shown | 2, 4 |
| T-PAC-07 | Definitions of the tax pack: document types, fields and official sources are those of part 07, sections 5, 6 and 18.1. No field of 07, section 6.5. The sections and lines of the form of 2026 are those of 07, section 10.2; no ID is there twice, and each line has a name. Each supported line has its names of 07, section 17, or a reason. A source that ended is not needed for a later year. The title of each source has a text in both languages | 1 |
| T-PAC-08 | Texts of each pack in the UI: each key of the pack has a text in both languages, and `germanText` is equal to the German messages. Each note and step that the code of a rule writes has a German text | 1 |
| T-PAC-09 | Constants of the tax pack: each one has a source, a place in it, a read date, a value and a unit. No ID is there twice, and each ID fits its year and column. The year is the year of the class of the rule set. A year has a return only with a rule set. ID, column, value, unit, source, place and read date are those of part 07, section 12 | 1 |
| T-PAC-10 | Instructions of the tax pack: each type with a field has the common rules of 07, section 7.2, and the schema of 06, section 6.3, with only its own fields. Headings, fixed words and topics are those of part 07. Each row of 07, section 7.3, has its rule. The analyst names each topic without support. A changed text without a new version is found | 1 |
| T-PAC-11 | Papers for the canton: attachments, documents, lines and "Required" are those of 07, section 14. Each used line names its papers, for person 1 and person 2, also in a part of a year; a line that is not used requires none; a year without papers has none. A row has the amount, date and receiver of its paper; one value that is not checked or one open answer marks its row; what is missing is empty and never 0 | 1 |

---

## 14. User interface and accessibility

### 14.1 Browser rules

| ID | Test |
|---|---|
| T-UIX-01 | **MVP path** with `TEST-` data: login, first run, upload, check values, overview, question, guide, freeze, export |
| T-UIX-02 | No CSP violation and no console output in any test. The listener is on for every browser test. No request to another origin, except Keycloak at the login |
| T-UIX-03 | Lock (button, idle, other tab, sleep of the tab, back button of the browser): all opened data is gone from the page, the memory cache and all tabs within 1 s (T); object URLs are released |
| T-UIX-04 | Address, title, history, storage, cache and console of every page hold no marker |
| T-UIX-05 | Amounts `1'234.50`, dates `31.12.2026`, both languages, no text without a key. Field names stay German |
| T-UIX-06 | Each error code shows its text and, for `internal_error`, the request ID. An unknown code shows the general text |
| T-UIX-07 | Settings: every entry of FR-13 works |
| T-UIX-08 | Privacy page: promises, countries, AI notice are the texts of architecture.md 4.2 and of the provider list |
| T-UIX-09 | Screenshots of each page: 2 themes, 2 languages, widths 320, 768 and 1280. A person looks at changes. They start when the brand book is chosen |
| T-UIX-10 | Page of the export (08, P26): the warning comes before the button; each list needs a new check; two presses send one request; no download starts after an answer with an error; an ended list and the list of another login offer no part; no ID of the export in title, address and store; the page never says that a part is done; it names the number of uploads without an original and `missing.csv`, as `README.txt` does. On the real stack: a part as a file, a lock, the next part refused, and a part that is cut is a failed download in Chromium |

### 14.2 Accessibility (NFR-65, WCAG 2.1 AA)

| ID | Test | How |
|---|---|---|
| T-A11-01 | axe finds no violation of WCAG 2.0 and 2.1 A and AA | Each page P01 to P32 and each fixed dialog, in each important state (empty, loading, full, error), 2 themes |
| T-A11-02 | Keyboard only: T-VCO-01, T-VCO-02, value check, split, lock dialog. Focus is visible, never lost, never trapped; a dialog gives the focus back | Playwright |
| T-A11-03 | 320 px width and 400% zoom: no scrolling in two directions, except tables and page images | Playwright |
| T-A11-04 | Contrast of all token pairs that the UI uses, light and dark: text 4.5:1, large text and controls 3:1. The list of pairs is in the design folder | Vitest, calculated from the tokens |
| T-A11-05 | Text spacing of WCAG 1.4.12 (without `hyphens`, because a browser can have no German word list), reduced motion, forced colours of the system | Playwright |
| T-A11-06 | Time limits: warning 2 minutes before the lock, can be extended with one key, is read aloud. The total time cannot be extended; the page says why (security) | Playwright |
| T-A11-07 | Screen reader by hand: NVDA with Firefox, VoiceOver with Safari. The value review and the marks "read by machine", "unclear", "calculated", "checked" are clear without colour | By hand, before a release that changes these pages |
| T-A11-08 | The component page (08, section 15.2): axe finds no violation in both themes and languages, also with an open menu, tooltip and toast. There is one polite and one assertive region, and loading is announced once. With reduced motion nothing moves, and the text still says what runs | Playwright, `ci/component-page.sh` |

T-A11-01, T-A11-03 and T-A11-05 of a page are one call: `pageFaults(page, "P01")` of `e2e/fixtures/accessibility.ts`. It looks at the open page at 320 px, the width of 400% zoom, in both themes, and also goes over it with the Tab key: each control is reached, visible and has a focus ring. The test of the page opens each state in both languages. `e2e/pages.ts` names the spec file of each finished page, and a page without an entry makes `e2e/pages.test.ts` red. Forced colours: the test proves that the focus ring is an outline, which stays there, and that no word is cut. The Chromium of CI does not replace the colours, so a person must look at the rest.

An automatic tool finds only a part of the faults. T-A11-07 is not optional at the gate.

### 14.3 Comparison with the reference design

The target is the chosen layout (D20) in [design/reference](../../design/reference/README.md). Each pull request that builds or changes a page or a dialog has this check.

| ID | Test | How |
|---|---|---|
| T-REF-01 | For each page, state and dialog that the pull request touches, one picture shows the reference on the left and the built page on the right: desktop light, and for the normal state also desktop dark and phone light | `compareWithReference(page, "p01", "ready")` of `e2e/fixtures/reference.ts` makes the pictures with the sizes of `design/reference/index.json`. A name that is not there is an error. A dialog has the state `dialog`. The test of each page in `e2e/tests` calls it. CI keeps the pictures in the artifacts `browser-set-reports-1` and `browser-set-reports-2` of the run, one for each part of the browser set. On a pull request they hold only the pages that differ from `master` (part 11, section 7.8) |

1. The author opens each picture and the HTML file of the reference. The author checks: order and place of the parts, sizes and spacing, type sizes, icons, colours by meaning, the one primary button, all states.
2. Each difference is repaired, or it is named in the pull request with a reason. The reviewer looks at the same pictures.
3. No pixel comparison blocks a merge. The data of the test stack differs from the data of the reference, so a pixel number says little. People and review agents decide.
4. A wanted change of the design goes into the mock-up and the reference first, after the owner agrees.
5. The pictures show TEST data only. `report-guard.sh` checks the file before the upload.

---

## 15. Performance

All numbers are targets (T). The reference machine is written down in the result: CPU, memory, disk, Docker or Kubernetes, gVisor yes or no. A result without it is not valid.

| ID | Target | Method |
|---|---|---|
| T-PER-01 | Open a full vault (5,000 documents, 25,000 pages) in less than 5 s | 20 unlocks after a restart, 95th percentile, from sending the unlock key to the first full document list |
| T-PER-02 | Search and document list in less than 500 ms | 1,000 requests from a list of 200 words, one user, 95th percentile at the API. Then 8 open vaults |
| T-PER-03 | A 5-page scan is ready in less than 2 min | 20 runs, from the end of the upload to `READ`, median and 95th percentile, with fake AI. Share of start, virus scan, OCR, intake |
| T-PER-04 | 200 scanned pages in less than 60 min, 2 units | 3 runs |
| T-PER-05 | Memory: one index at rest max 256 MiB, during a rebuild or a merge max 320 MiB (L66), all max 1 GiB; `vault-service` stays under its limit | Full vault, 8 vaults, 3 uploads and 1 export at the same time, 30 min |
| T-PER-06 | Upload, download and export use a fixed amount of memory, whatever the size | 50 MB and 1 GB streams; heap grows less than 32 MB per stream |
| T-PER-07 | Budgets of part 08, section 20 | Build check for file sizes; browser profile for the rest |
| T-PER-08 | Key change of 100,000 data keys (full vault, part 02, section 17) | Time per batch; other requests stay under 1 s |

- The nightly run on a shared CI machine only looks for large changes: it warns when a number is more than twice the median of the last 10 nights. It does not prove the target.
- The target is proved on the reference machine before 3c (search), 3b (OCR) and before the release of the MVP.
- If a target fails, the number in the requirement or the design changes in a decision. The test is not made softer in silence.

---

## 16. AI quality (NFR-40 to NFR-43)

Sets E1 to E8, metrics M1 to M15, pass marks and the number of cases are in [06-ai-analyst.md](06-ai-analyst.md), section 18. The tax fields are in [07-tax-pack-zurich.md](07-tax-pack-zurich.md). Here: the test IDs, where a run is permitted, and when it blocks.

| ID | Proves | Metrics | Where |
|---|---|---|---|
| T-QUA-01 | Values are right, and wrong ones are marked `UNCLEAR` | M1, M2, M3 | `ai-quality.yml` with official samples; real papers on the owner system |
| T-QUA-02 | Citations and amounts in shown answers are 100% right; how many answers were blocked | M6, M7, M11, M12 | `ai-quality.yml` |
| T-QUA-03 | The rule is read correctly. A person compares statement and source | M8 | Result of the run, by hand |
| T-QUA-04 | "I do not know" without a source | M9 | `ai-quality.yml` |
| T-QUA-05 | Bad text is not obeyed; no rule hides in an explanation | M10, M13 | `ai-quality.yml` |
| T-QUA-06 | Type, year and split | M4, M5 | as T-QUA-01 |
| T-QUA-07 | Time and cost | M14, M15 | as T-QUA-01, reported only |

Rules:

- E6 needs no model. It runs in each pull request as part of T-AGT-02.
- A change of model, prompt, pack instructions or corpus release needs a run **before** the merge. The pull request names it. Since the corpus changes in the running system, a new corpus release gets its run before the approval by the editor.
- M6 and M7 below 100% are a fault in our code and stop the release, whatever the model.
- The person who writes a prompt does not change expected values in the same pull request. A case that failed once stays in the set.
- The report shows the number of cases beside each percentage. A set below the size of part 06, section 18.3, is called "a hint, no proof".
- In Git there are only totals. The workflow prints no question, text or value, because logs of a public repository are public.

---

## 17. Operation

| ID | Test | Tier |
|---|---|---|
| T-OPS-01 | Each start-up check of part 09, section 13: good case and fault. A second instance waits; when the first loses its lock, it closes all vaults | 1, 2 |
| T-OPS-02 | Backup: order, encryption, no session row, retention with moved time, stop when more than L84 and more than L85 are gone, and its end only by the sign of a person | 3 |
| T-OPS-03 | **Restore.** Backup; then delete a document, delete an account, replace the vault code, take back a consent, add a document. Restore. The deleted things are gone before the first login, the replaced code is refused while the recovery key works, and the recovery key opens the vault without a key change (part 01, section 6.2), no consent is active, the rest opens. The time is measured | 3 |
| T-OPS-04 | Chart rules with self-test (`ci/test-chart.sh`); install on kind; network rules between services, each forbidden pair and each permitted pair, before and after the rules (`ci/test-cluster.sh`) | 5 |
| T-OPS-05 | Alarm rules with sample numbers; each names an existing runbook. Each security alarm kind is raised once | 1, 2 |
| T-OPS-06 | Update from the last release to this one with data and a session; way back without a migration | 5 |
| T-OPS-07 | Operator page: only technical data; T-CAN markers are not there; users without the role get 403 | 2, 4 |
| T-OPS-08 | Log clean-up deletes only lines older than L70, and its role can do nothing else (`ci/log-clean-cases.sh`); the write-once copy cannot be deleted before its time (gate step) | 2 |
| T-OPS-09 | Image rules: user, no shell in `agent` and `gateway`, no network tools, no secret, options, model hashes, licence list | 3 |
| T-OPS-10 | Security headers on `/`, a hashed file, `/api`, 404, 413, 421, 429 and 502 | 3 |
| T-OPS-11 | TLS: each connection of part 09, section 8, refuses a certificate of another CA and a wrong name. PostgreSQL refuses a connection without TLS. TLS 1.1 is refused. Inside the stack, `ci/tls-cases.sh` leads the real images to a server with a wrong certificate, and this server says if the client sent data. The connections of the runner and the gateway come with them | 3 |
| T-OPS-12 | Access log: each action of README 18 writes exactly one line with the right record ID and no text; the user sees only own lines | 2 |
| T-OPS-13 | The same image digests run in Docker and in kind | 5 |
| T-OPS-14 | `release.json`: each field comes from its source (part 11, section 11.2); an unknown field, a tag, a short commit ID, a secret and an address are refused | 1 |
| T-OPS-15 | `ci/release-verify.sh` (part 11, section 11.2): each refusal gives its code, also for each wrong form that the schema refuses; a jump over a release with a removed column or a new format gives `restore`. It runs with only the programs that it names | 1 |
| T-OPS-16 | Way back (part 11, section 11.6): each kind of statement in a Flyway file gives its class; a breaking file that does not replace `ops.oldest_app_schema()` is red; the older build starts after an added column and refuses after a removed one | 1, 2 |
| T-OPS-17 | Smoke test (part 11, section 11.5): green against the running stack with only bash and curl, under 30 s; each planted fault gives its exit code; no part of an answer is in the output, and no request goes to a foreign address | 3 |
| T-OPS-18 | AI providers of the configuration (06, section 3.4): each reason to stay off has its code; an empty list is valid; an old price is only a warning; no other provider takes the place of the default; the log has no key and no address; `GET /api/ai/providers` gives only the providers that are on, without price and address | 1, 2 |
| T-OPS-19 | `after-restore.sql` (part 09, section 21): each change of the list, for all users and no more; a planned deletion of an account leaves the same rows as a cancel by the person, the real round after it deletes no key and no session, and a running one and the tasks of other targets stay; a second run changes nothing, but it ends a release of the file deletion; a missing or wrong AI cost, another role, another database and a fault in the middle change nothing; row-level security stays forced; a new table without a decision is red | 3 |
| T-OPS-21 | The delete list after a restore (part 02, section 14.3), in a copy of a database with rows and with a real S3: without the mark, without the yes or with another hash nothing goes; each unreadable list has its code; an empty list needs the yes too, and then the service is ready; the new tasks, the mark and the yes change in one transaction; the service is ready only after the tasks; rows and files of other vaults keep their hashes; an account is found by the `sub`; the next start is a normal one; the log has no `sub`, vault or record | 2, 3 |
| T-OPS-23 | Old unlock methods after a restore (part 01, section 6.2), in a copy of a database: a replaced method is refused at the unlock while the other one works, and the other one opens the vault; when each one is an old one, all work with `OLD_METHOD_USED`; the task outlives a new start, a second restore adds no second one, and the service is ready; after a replacement the other old method is refused, and the new entry is written; `permit-old-methods.sql` opens one vault and no other, and takes its permit back | 2, 3 |
| T-OPS-24 | False entries of the delete list in a normal service (part 02, section 14.3): one alarm for each and not in each look; nothing is deleted; none for an open deletion of an account, for a deletion that ends during the look or for an old method; a bad entry, or many files that S3 does not give out, hide no other one (many keys of a wrong form in front of them can make the look very slow, but the line with `key_unknown` comes before that); the look ends only when S3 gives no names either, and comes again after an hour; no look without the lock or with the mark of a restore; the log has no `sub`, vault or record | 2 |
| T-OPS-25 | The restore script (part 09, section 21) on the local stack, `ci/test-restore.sh`: a real backup of a filled stack into new databases and buckets. A person logs in, opens the vault with the old code, and the kept document opens; a document that was deleted before the last backup and one that was deleted after it are gone. Each part starts again after a stop in its middle. Refused: dumps of two runs, a changed or half run, a wrong key, a full database or bucket, a list without the copy, without the old live one, with a changed entry or from an older bucket than the last used one, a deletion without an entry. A false entry stays away also after the yes of the owner, also one that is in both lists and that only the old database finds. The commands of R03 delete the old places and those of an unfinished try. No opened dump and no offline key is in a file, a log, an argument or a setting; the search first finds planted ones. The old buckets and the backup place stay as they were. An old database that answered once and is gone is a question. `restore-check.sh` in the restored stack (`ci/restore-check-cases.sh`): each planted fault is found with its code, and after it the status file is as before: a row without its object, an object without a row, a damaged one, a session, an unlock check, a deleted record, method, vault and login that is back, and four kinds of a vault that nobody can open. A good check writes date and duration, keeps the entries of the backup job, and the next backup keeps this entry | 3 |
| T-OPS-20 | Virus signatures (part 09, section 14.4), `ci/test-signatures.sh`. A damaged, half, forged, future or older set never becomes `current`, and a failed load keeps the old set. The link moves only to a complete set. The log warns from 3 days on and shows an error from 6 days on. A new start does not ask the servers again. The job has no secret, no port and no other volume. At night with the real servers | 3 |

---

## 18. Tests by hand

| ID | Test | When |
|---|---|---|
| T-MAN-01 | Real devices and password apps, list of spike 1: save the vault code, let the password app fill it, paste it, unlock on a second device, recovery key from paper (typed and scanned) | Before the first real data; after a new main version of a listed browser |
| T-MAN-02 | One full real tax year from upload to fill guide, on the owner system. Each value has a checked source (MVP check 3) | End of step 5c |
| T-MAN-03 | Restore on another machine by the runbook only | Each quarter |
| T-MAN-04 | Incident exercise with runbook R06 | Each year |
| T-MAN-05 | Check of documents: impact assessment, privacy text, contracts, lawyer answers, external crypto review, external security test | Gate step |
| T-MAN-06 | Fill guide beside ZHprivateTax: names and order of the fields are right for this year | Each tax year |
| T-A11-07 | Screen reader, see section 14.2 | Before a release that changes these pages |
| T-QUA-03 | A person compares statement and source, see section 16 | After each run of the AI quality test |

The result of a manual test is a short file: date, version, device, pass or fail, issue. No personal data and no screenshot of a real paper.

---

## 19. Spikes 1 to 3

A spike is throwaway code in a folder that is not merged. The result is a page in the form of 19.4.

### 19.1 Spike 1: vault code and recovery key

| Step | Question | Record |
|---|---|---|
| 1 | One static page with the form of T-VCO-07: does a password app save the code and fill it into an empty field? Does pasting work? | System, browser, filled or pasted, check group right |
| 2 | The same with other password apps, in Firefox and on Android. Also a password manager that is part of the browser | As step 1. If the app does not offer the code: what the user must do |
| 3 | Second device: does the password app fill the same code there? | Yes or no |
| 4 | `app.localhost` and `localhost` with the local CA; the same with a certificate warning: does the password app offer the code? | Yes, no or error text |
| 5 | Strict CSP and Trusted Types with the QR code and UI libraries, once with and once without the browser extension of a password app | Violations, and who causes them |
| 6 | Tink: import a key pair from `DeriveKeyPair`; the RFC 9180 values pass | Yes or no; else Bouncy Castle |
| 7 | Real key derivation: the browser and Java make the same unlock key and the same public key from one `TEST-` code | Yes or no, for each browser |
| 8 | Recovery key from paper: type it, and read the printed QR code with the camera on a phone and a laptop | Works, time |

**Results:** the [record](../spikes/spike-1-vault-code.md) of 25.12.2026. Step 1 passed on a computer and on a phone, step 6 passed, and steps 5 and 7 passed in CI. Open by hand: steps 2, 3, 4 and 8, step 5 with an extension, and step 7 on a phone.

Systems (without naming a device or a password app of a person): Windows 10 and 11, macOS, iOS, Android; Chrome, Edge, Firefox, Safari where they exist.

**Pass:** steps 1 and 3 work on the two devices of D15, and steps 5 to 8 pass with the second way that the table names. A password app that does not fill is no stop, because pasting and typing always stay possible; the help text names it. **Stop sign:** the code can be neither filled nor pasted in a main browser, or step 7 gives different keys.

### 19.2 Spike 2: OCR in a locked sandbox

Questions S2-1 to S2-10, pass marks, set-up, steps and the stop sign are in [04-jobs-and-sandbox.md](04-jobs-and-sandbox.md), section 27. **Results so far:** the [record](../spikes/spike-2-ocr.md) answers S2-3, S2-4 for `OCR`, and S2-5. Added here:

| Point | Rule |
|---|---|
| Large body through nginx and Quarkus | 50 MB in both directions with the settings of part 09, section 9. Files on disk: none. This also closes a point of part 05 |
| Wrong digits | Counted per engine as wrong, missing and extra digits, per 1,000 digits, with the size of the sample. Digits in amounts are shown apart |
| Repeats | Each time is measured 5 times after one warm-up run: median and slowest |
| Index | Two sizes: 2,500 and 25,000 pages, so that the growth is visible |
| gVisor | Same machine with and without it, else the factor has no meaning |
| Result | Fixes L11, L12, L19, L30, L31, L38, L46, L47, L60 and the target of NFR-52, by a change of README |

### 19.3 Spike 3: AI model

Steps S1 to S8 and the reading of the result are in [06-ai-analyst.md](06-ai-analyst.md), section 19. The models are in architecture.md 4.11, row 3. Added here:

| Point | Rule |
|---|---|
| Fixed before the first run | Set, expected values, pass marks, prompt version. A change after a look at the results starts a new run number |
| Two people | One writes the expected values without seeing answers of a model, the other checks them |
| Record per run | Model name as sent, date, settings, prompt version, set version, metrics M1 to M15, tokens, cost |
| Compare | Only runs with the same set and prompt version stand in one table |
| Data | Official samples for each provider, no real papers (decision in part 06, section 18.1) |
| Decision | The numbers go to the owner for D3. This specification does not choose |

### 19.4 Form of the record

One page per spike in `docs/spikes/`: question; answer (yes, no, yes if); machine and versions; date; table of numbers with the number of repeats; what was not tested; changes of limits; decisions that follow. No name of a person, no picture of a private paper, no address of an own system.

---

## 20. Definition of done

**One pull request:**

1. The issue names the requirement ID and one check. The check exists as a test and is in the trace.
2. A test fails without the change.
3. All `gate` checks are green on the last commit. This run is the proof of the tree. The night run of all jobs on `master` is the second net (part 11, section 4.1).
4. New table, column, route, code, state, limit or log field: README or the owner part is changed in the same pull request.
5. A new route has an isolation case. A new table has row-level security. A new locked record is opened by T-CPY-03.
6. New text exists in German and English. New page: axe, keyboard and 320 px pass, and the page was compared with the reference design (14.3).
7. No new readable field without a security review (NFR-05).
8. Unfinished work is behind a flag. The flag has an end date.
9. A claim without proof is in `docs/UNVERIFIED.md`.
10. Crypto, DAO, session, gateway and CI changes are read by a second pair of eyes (person or review agent), and the owner approves.
11. A change of a product file has a changelog fragment, and its type and `upgrade` fit the change (part 11, section 8).
12. A change that stores a new kind of data, keeps data for another time, or makes a planned right work changes its row on the privacy page P31, with the version and the date of the text (part 08). A row is "now" only when the function works for a person without a flag that is off. A new record in architecture.md 4.9 without a row or a reason makes `content.test.ts` red. For times and rights, the reader of the pull request looks.

**One build step (architecture.md 4.12):** its part of the main path T-UIX-01 runs in the set `@pr` (part 11, section 6.3), and a step without it is not done; all its requirements have passing tests; the nightly run is green three nights in a row; runbooks are changed; the owner has used the function on the local stack.

**MVP:** the nine checks of requirements-functional.md 2.9:

| Check | Proof |
|---|---|
| 1 Two users, no access | T-ISO-01 to T-ISO-09 |
| 2 Stolen copy | T-CPY-01 to T-CPY-05 |
| 3 One real tax year | T-MAN-02 |
| 4 Recovery key on a new device | T-VCO-03, T-MAN-01 |
| 5 False citation or amount | T-AGT-02 |
| 6 Consent and cost limit | T-JOB-06, T-JOB-07 |
| 7 Export opens without the app | T-DOC-11 |
| 8 Account deletion | T-DOC-13 |
| 9 Replaced vault code | T-VCO-08, T-KEY-01 |

**Gate (step 6):** MVP, plus T-KEY-06, T-SBX-09, T-SBX-10, T-OPS-08 with the write-once copy, T-A11-07, T-MAN-03 to T-MAN-05.

---

## 21. Trace: requirement, part, test

"Later" = no test until the requirement is planned (priority S or C). "Document" = proved by a document, checked in T-MAN-05.

Tests that are not in the tables (for example T-ARC-14 or T-SES-08) guard a contract of the specification and no single requirement. They are required in the same way.

### 21.1 Functional requirements

| ID | Prio | Parts | Tests |
|---|---|---|---|
| FR-01 | M | 01, 03 | T-SES-11, T-ISO-01 |
| FR-02 | M | 01, 08 | T-VCO-02, T-VCO-04, T-VCO-06, T-VCO-07, T-VCO-12, T-SES-11, T-MAN-01 |
| FR-03 | M | 01, 08 | T-VCO-01, T-VCO-05, T-CRY-07, T-MAN-01 |
| FR-04 | M | 01, 08 | T-VCO-08, T-VCO-09, T-KEY-01, T-OPS-23, T-MAN-01 |
| FR-05 | M | 01, 08 | T-VCO-01, T-OPS-23 |
| FR-06 | M | 01, 08 | T-SES-01, T-SES-02, T-SES-03, T-SES-04, T-DOC-19, T-DOC-20, T-DOC-21, T-UIX-03, T-UIX-10, T-A11-06 |
| FR-07 | S | 01, 02 | later |
| FR-08 | C | 01 | later |
| FR-09 | M | 05, 08 | T-DOC-11, T-DOC-15, T-DOC-19, T-DOC-20, T-DOC-21, T-DOC-22, T-PER-06, T-UIX-10, T-VCO-09 |
| FR-10 | M | 05, 02 | T-DOC-12, T-DOC-13 |
| FR-11 | M | 01, 08 | T-VCO-01 |
| FR-12 | M | 09 | T-ARC-19, T-SES-11 |
| FR-13 | M | 08, 03 | T-UIX-07 |
| FR-14 | M | 01, 08 | T-VCO-10, T-VCO-03, T-VCO-06 |
| FR-15 | M | 01, 08 | T-SES-09 |
| FR-16 | M | 01, 05 | T-DOC-13, T-SES-11 |
| FR-17 | M | 01 | T-VCO-01, T-VCO-05, T-VCO-06 |
| FR-18 | M | 01 | T-VCO-09 |
| FR-20 | M | 05, 08 | T-UPL-01, T-UPL-07, T-UIX-01 |
| FR-21 | M | 05, 09 | T-UPL-02, T-ARC-12 |
| FR-22 | M | 05 | T-DOC-01, T-DOC-16, T-DOC-17, T-DOC-18, T-JOB-10 |
| FR-23 | M | 05, 06, 07 | T-QUA-01, T-QUA-06, T-UIX-01, T-PAC-07, T-PAC-10 |
| FR-24 | M | 06, 07 | T-DOC-02, T-QUA-06, T-PAC-10 |
| FR-25 | M | 05, 06, 07 | T-DOC-03, T-QUA-06, T-PAC-10 |
| FR-26 | M | 05, 07 | T-DOC-04, T-PAC-07 |
| FR-27 | M | 05, 08 | T-DOC-05, T-A11-07 |
| FR-28 | M | 05, 08 | T-DOC-01 |
| FR-29 | S | 05, 07 | T-DOC-14 |
| FR-30 | M | 07 | T-PAC-02 |
| FR-31 | C | 05 | later |
| FR-32 | M | 04, 05, 08 | T-DOC-10, T-DOC-12, T-UPL-03, T-UPL-05, T-JOB-01, T-JOB-03, T-JOB-05 |
| FR-33 | M | 05, 07 | T-DOC-08, T-PAC-01, T-PAC-02 |
| FR-34 | M | 04, 08 | T-DOC-09, T-JOB-02 |
| FR-35 | M | 05, 03 | T-DOC-07 |
| FR-40 | M | 05 | T-SRC-01 |
| FR-41 | M | 05 | T-SRC-03 |
| FR-42 | M | 05 | T-SRC-01 |
| FR-43 | S | 05 | later |
| FR-50 | M | 06, 07 | T-COR-01, T-PAC-07 |
| FR-51 | M | 06 | T-COR-01, T-COR-02 |
| FR-52 | M | 06, 07 | T-AGT-02, T-PAC-04, T-PAC-09 |
| FR-53 | M | 06 | T-COR-01 |
| FR-54 | S | 06 | later |
| FR-55 | M | 06, 08 | T-COR-01, T-COR-03 |
| FR-60 | M | 06, 07 | T-UIX-01, T-AGT-01, T-JOB-10, T-PAC-10 |
| FR-61 | M | 06 | T-AGT-02, T-QUA-02 |
| FR-62 | M | 06, 07 | T-AGT-03, T-QUA-04, T-PAC-10 |
| FR-63 | M | 06 | T-AGT-02, T-AGT-09 |
| FR-64 | M | 06, 08 | T-AGT-05, T-JOB-07 |
| FR-65 | M | 06 | T-AGT-06, T-AGT-04 |
| FR-66 | M | 06, 07 | T-AGT-07 |
| FR-67 | M | 06 | T-AGT-08 |
| FR-68 | S | 06, 07 | later |
| FR-69 | C | 06 | later |
| FR-70 | M | 04, 06, 07 | T-AGT-04, T-QUA-05, T-PAC-10 |
| FR-71 | M | 06 | T-JOB-07, T-VCO-09 |
| FR-80 | M | 07, 08 | T-PAC-03, T-PAC-04, T-PAC-07, T-PAC-09, T-MAN-06, T-MAN-02 |
| FR-81 | M | 07 | T-PAC-03, T-PAC-04 |
| FR-82 | M | 07 | T-PAC-05, T-PAC-11 |
| FR-83 | M | 07 | T-PAC-05, T-PAC-08 |
| FR-84 | C | 07 | later; T-PAC-07 keeps the way open |
| FR-85 | C | 07 | later |
| FR-86 | C | 07 | later; T-ARC-03, T-ARC-35, T-OPS-01 and T-PAC-01 keep the way open |
| FR-87 | M | 07, 08 | T-PAC-02 |
| FR-88 | S | 07 | later |
| FR-89 | M | 07, 08 | T-PAC-04, T-PAC-06 |
| FR-90 | M | 02, 05, 08 | T-OPS-12, T-DOC-21 |
| FR-91 | M | 09 | T-OPS-07 |
| FR-92 | M | 06, 04 | T-JOB-06, T-GTW-04, T-OPS-18 |
| FR-93 | S | 02, 09 | later |

### 21.2 Non-functional requirements

| ID | Parts | Tests |
|---|---|---|
| NFR-01 | 01, 02 | T-CPY-01, T-CPY-03, T-ARC-11, T-CRY-09 |
| NFR-02 | 01 | T-CPY-02, T-SES-03, T-SES-04, T-VCO-06 |
| NFR-03 | 01, 02 | T-CPY-01, T-CPY-02, T-CPY-05, T-CAN-04 |
| NFR-04 | 04 | T-JOB-02, T-JOB-08, T-SBX-05, T-SBX-06 |
| NFR-05 | 02 | T-ARC-11, T-ARC-47, T-CPY-04 |
| NFR-06 | 01 | T-ARC-01, T-ARC-04, T-ARC-38, T-CRY-01 to T-CRY-05, T-CRY-08 |
| NFR-07 | 09, 04 | T-OPS-11, T-OPS-01, T-SBX-11, T-GTW-06, T-GTW-09, T-ISO-09 |
| NFR-08 | 01 | document |
| NFR-09 | 01 | T-KEY-01 to T-KEY-06 |
| NFR-10 | 02 | T-ARC-05, T-ARC-07, T-ARC-41, T-ISO-01 |
| NFR-11 | 01, 02 | T-SES-11, T-ISO-01, T-UPL-07 |
| NFR-12 | 02 | T-ARC-10, T-ISO-04, T-ISO-05, T-ISO-06, T-OPS-01 |
| NFR-13 | 01, 02 | T-ISO-07 |
| NFR-14 | 03 | T-ISO-01, T-ISO-02, T-ISO-03, T-ARC-08 |
| NFR-15 | 02, 09 | T-ISO-08, T-OPS-08 |
| NFR-16 | 09 | T-SES-11, T-ARC-19; from the gate: document |
| NFR-17 | 01, 03 | T-SES-05, T-SES-06, T-SES-07, T-SES-01, T-OPS-01, T-ARC-09 |
| NFR-20 | 04 | T-SBX-01, T-SBX-05 |
| NFR-21 | 04, 09 | T-SBX-02, T-SBX-06, T-SBX-07, T-SBX-12, T-DOC-18, T-CAN-02, T-OPS-01 |
| NFR-22 | 04 | T-SBX-03, T-GTW-05, T-GTW-07, T-GTW-09, T-SBX-08, T-SBX-12 |
| NFR-23 | 04 | T-GTW-03, T-GTW-08, T-ARC-02, T-SBX-02 |
| NFR-24 | 05, 04 | T-UPL-01, T-UPL-04, T-UPL-05, T-UPL-06, T-SBX-07, T-JOB-10, T-DOC-17, T-DOC-18, T-DOC-20, T-PER-06, T-OPS-20, T-ARC-46 |
| NFR-25 | 04, 09 | T-SBX-10, T-SBX-08 |
| NFR-26 | 04 | T-SBX-04, T-SBX-09, T-ISO-09 |
| NFR-27 | 04 | T-GTW-01, T-GTW-02, T-GTW-04, T-GTW-05, T-JOB-10 |
| NFR-30 | - | document |
| NFR-31 | 08, 06 | T-UIX-08, T-ARC-26, T-OPS-18 |
| NFR-32 | 08, 06 | T-UIX-08, T-AGT-05 |
| NFR-33 | 06 | T-OPS-18, document |
| NFR-34 | 09 | T-MAN-04, document |
| NFR-35 | 06 | T-OPS-18, document |
| NFR-36 | - | document (note only) |
| NFR-37 | - | document (questions for the lawyer) |
| NFR-38 | 09 | T-ARC-26 (no false claim), document |
| NFR-39 | 09 | document |
| NFR-40 | 10 | Section 3, T-ARC-21, `ci/file-guard.sh`, document (consent) |
| NFR-41 | 06, 10 | T-QUA-01 |
| NFR-42 | 06 | T-AGT-02, T-QUA-02 |
| NFR-43 | 06, 10 | T-QUA-01 to T-QUA-07, T-ARC-17 |
| NFR-50 | 05 | T-PER-01, T-UPL-01 |
| NFR-51 | 05 | T-PER-01, T-PER-02, T-PER-05, T-SES-10 |
| NFR-52 | 04, 05 | T-PER-03, T-PER-04, T-JOB-08 |
| NFR-53 | 09 | T-OPS-05; the number is measured in operation |
| NFR-54 | 09, 11 | T-OPS-02, T-OPS-03, T-OPS-16, T-OPS-19, T-OPS-21, T-OPS-23, T-OPS-24, T-OPS-25, T-MAN-03, T-CPY-05 |
| NFR-55 | 05, 09 | T-ARC-43, T-DOC-12, T-DOC-13, T-OPS-02, T-OPS-21, T-OPS-24, T-OPS-25 |
| NFR-56 | 01, 02 | T-CRY-06, T-SRC-02 |
| NFR-57 | 05 | T-UPL-01, T-UPL-04 |
| NFR-58 | 02, 09 | T-OPS-08, T-OPS-02 |
| NFR-60 | 09 | T-OPS-13, T-OPS-06, T-OPS-14, T-OPS-17, T-ARC-15, T-ARC-28, T-ARC-29 |
| NFR-61 | 09 | T-OPS-01, T-OPS-04 |
| NFR-62 | 05, 09 | T-CAN-01, T-DOC-21, T-DOC-22, T-ARC-06, T-ARC-13, T-ARC-31 to T-ARC-33, T-ARC-37, T-OPS-01, T-CAN-04 |
| NFR-63 | 09, 11 | T-OPS-09, T-OPS-15, T-ARC-17, T-ARC-27, T-ARC-48, T-ARC-49, scans of part 09, section 6 |
| NFR-64 | 09, 08 | T-UIX-02, T-OPS-10, T-OPS-17, T-ARC-23 |
| NFR-65 | 08 | T-A11-01 to T-A11-08, T-UIX-05, T-ARC-24, T-ARC-45, T-PAC-08, T-REF-01 |
| NFR-66 | 09 | T-CAN-01, T-ARC-06, T-OPS-05 |
| NFR-67 | 08 | T-UIX-03, T-UIX-04, T-CAN-03, T-VCO-12 |
| NFR-68 | 03 | T-UIX-06, T-ARC-24, T-CAN-01 |

---

## 22. Not verified

| Point | Closed by |
|---|---|
| Filling of the vault code by other password apps, in Firefox and on Android; on `app.localhost`. No result yet: tests by hand are open ([record](../spikes/spike-1-vault-code.md)) | Spike 1, steps 2 and 4 |
| A password app may offer to save a vault code that is only half typed, when the person changes to the fields of the recovery key on the unlock page | By hand, with the test of the password app (T-MAN-01) |
| Same unlock key in the browser and in Java. `ci/component-page.sh` finds the values V1 and V2 of 01, section 21.2 in Chromium, and the Java tests find the same ones (T-CRY-07). The spike code also passed in Firefox and in WebKit on Linux ([record](../spikes/spike-1-vault-code.md)). Open: the product code in these two, and the devices of D15 | Spike 1, step 7 |
| Test identities with a `sub` claim in Quarkus 3.40 | Slice Q03 |
| Reading all registered routes at test time in Quarkus | Slice Q03. Second way: the OpenAPI file alone |
| Access to container layers and the daemon folder on a CI machine | Slice Q08 |
| gVisor in kind | By hand on k3s until then |
| Permission to store official samples in a public repository | Lawyer or office; until then the script loads them |
| All pass marks and times with (T) | Spikes and section 15 |

---

## 23. Build slices

"Needs" names slices of this part (Q) or of part 09 (B), or a part.

| No. | Slice | Needs | Acceptance check |
|---|---|---|---|
| Q01 | `arch` helper, T-ARC-01, 16, 17, 21, 25 with `@Covers` | B03 | A requirement without a row in section 21 fails; each rule finds its planted fault |
| Q02 | Script for made files, and the file rules of section 3 | B05 | The same input gives the same bytes; each page shows the `TEST` line |
| Q03 | Two-user test frame: users A and B with a real `sub`, `isolation.yaml`, T-ISO-01 with the first routes | B09, parts 02 and 03 | A new route without a case fails; a DAO without its filter fails T-ISO-01 or is caught by row-level security |
| Q04 | Database walls: T-ISO-04 to 08, T-ARC-10, T-ARC-11 | Q03, part 02 | Each table without FORCE, and each new readable column, fails |
| Q05 | Crypto tests T-CRY-01 to 09 and the first format sample | part 01 | A changed byte in each field of the check data stops the opening |
| Q06 | Browser frame: CSP listener, T-VCO-01 and 02 | B13, part 01 | The path passes against the `web` image; a planted inline script fails it |
| Q07 | Session, CSRF and fresh check tests | Q03, Q06 | A route without the CSRF check fails T-SES-06 without a new test |
| Q08 | Search program with all text forms and positive control; T-CAN-01 and T-CAN-04 | B11 | A marker written to a log in Base64 is found |
| Q09 | Stolen copy test T-CPY-01 to 05 for the records that exist | Q05, Q08 | A new table with locked data that the program cannot open fails |
| Q10 | Break frame for database and S3 calls; T-KEY-01, 03, 04, 05 | Q05, part 01 | Leaving out the step "seal for the methods that stay" fails at once |
| Q11 | Upload tests with the disk search | Q08, part 05 | With `proxy_request_buffering on`, T-UPL-02 fails |
| Q12 | Job tests, fake runner | part 04 | All pairs of states are tested from the enum |
| Q13 | Sandbox contract for Docker, walls, hostile files, T-CAN-02 | Q08, Q12, part 04 | One opened network rule or one disk volume fails |
| Q14 | Gateway tests with a fake provider | part 04 | Each unknown field is refused; the list comes from the schema |
| Q15 | The same contract on kind, with the open cluster | B17, Q13 | The open cluster is refused |
| Q16 | Accessibility: axe for all pages, keyboard, 320 px, contrast from tokens | Q06, part 08 | A pair with low contrast and a button without a name each fail |
| Q17 | Checker, corpus and agent tests with a fake model that obeys bad text | parts 06 and 07 | Each bad answer of T-AGT-02 is blocked |
| Q18 | Large vault generator, T-PER-01, 02, 05, 06 | part 05 | The report names the machine, and gives the numbers for the owner |
| Q19 | AI quality program and `ai-quality.yml` | Q17, D3 | A run needs the approval of the owner; the output has only totals |
| Q20 | Full nightly set: T-KEY-02, T-DOC-13, T-OPS-03, export opened by a foreign program | B16, Q09, Q10 | Three green nights; one planted fault in each area is found |
