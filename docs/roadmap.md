# Roadmap

State: 27.12.2026. 692 tasks in 12 goals. A script calculated the order from the "depends on" lists of the tasks. S is a small task, M is a larger one.

## Rules

1. Work on the lowest goal number first. Inside a goal, take the first free task of the list. A task is free when everything in its "depends on" list is done.
2. The order inside a goal puts the task with the longest way behind it first. So the longest chain keeps moving.
3. Goal R runs beside G1 to G3. It never takes the place of the main line.
4. A stop sign stops the work: E05-01 (repository), E01-12 (vault code), E02-17 (reading) and E03-17 (AI).
5. Until G4 is complete, the app holds only TEST data.

## Goals

| Goal | Priority | What you have after it | Tasks | M | Tasks for the owner |
|---|---|---|---|---|---|
| [G0](#g0) | 1 | **Prove the two things that can stop the project.** GitHub can build this repository, and the vault code can open a vault on your devices. | 13 | 4 | 6 |
| [G1](#g1) | 1 | **Each change is built and tested by itself.** Pipeline, first empty app, first browser test, release as a dry run. | 67 | 33 | 2 |
| [G2](#g2) | 2 | **You log in and unlock your vault.** Login, vault code, printed recovery key, lock. | 74 | 35 | 2 |
| [G3](#g3) | 2 | **You upload, see and delete documents.** The first useful app, with TEST data. | 23 | 15 | 0 |
| [R](#r) | 2 | **Prove reading and AI.** Spikes 2 and 3. They need no product code, so they run beside G1 to G3. A bad result changes G5 to G8, so know it early. | 34 | 20 | 8 |
| [G4](#g4) | 3 | **Safe enough for your real papers.** Key change, export, deletion, backup, restore, first release to the stage test. | 103 | 48 | 7 |
| [G5](#g5) | 3 | **The app reads and finds your papers.** Jobs, sandbox, OCR, search. | 90 | 45 | 1 |
| [G6](#g6) | 3 | **The AI finds values and you check them.** Consent, cost limit, side-by-side review, split of scans. | 61 | 27 | 1 |
| [G7](#g7) | 3 | **The analyst answers with sources.** Official sources, questions, tax pack Zurich, year analysis. | 87 | 41 | 2 |
| [G8](#g8) | 3 | **You finish one tax return.** Return fields, fill guide, attachments, frozen copy. This is the MVP. | 91 | 39 | 10 |
| [G9](#g9) | 4 | **Other households may join.** Security test, law, contracts, Swiss host. | 30 | 20 | 11 |
| [G10](#g10) | 4 | **Later ideas.** Only after a decision of the owner. | 19 | 11 | 4 |

Priority 1 is now, 2 is next, 3 is the rest of the first complete version (MVP), 4 is after it.

## Tasks that can start today

| Task | What | Who | Tasks that wait for it | Goal |
|---|---|---|---|---|
| [E05-01](https://github.com/artyomsv/scrivener/issues/83) | Prove that checkout works in the SHA-256 repository | agent | 630 | G0 |
| [E01-02](https://github.com/artyomsv/scrivener/issues/38) | Build a static test page that makes a vault code and reads it again | agent | 400 | G0 |
| [E01-01](https://github.com/artyomsv/scrivener/issues/37) | List the test devices for the vault code and choose the second device | **owner** | 396 | G0 |
| [E01-09](https://github.com/artyomsv/scrivener/issues/45) | Prove that Tink opens values sealed to a derived key pair | agent | 406 | G0 |
| [E07-01](https://github.com/artyomsv/scrivener/issues/151) | Record the chosen layout: The Desk (D20) | **owner** | 217 | G2 |
| [E02-01](https://github.com/artyomsv/scrivener/issues/49) | Make the TEST- pages, the known text and the hostile files | agent | 231 | R |
| [E02-03](https://github.com/artyomsv/scrivener/issues/51) | Build a trial image with three OCR engines and pinned models | agent | 231 | R |
| [E02-11](https://github.com/artyomsv/scrivener/issues/59) | Test the network walls and a trial probe on Docker | agent | 216 | R |
| [E02-12](https://github.com/artyomsv/scrivener/issues/60) | Provide a k3s test node with gVisor | **owner** | 216 | R |
| [E02-14](https://github.com/artyomsv/scrivener/issues/62) | Measure index size and opening time for 2,500 and 25,000 pages | agent | 215 | R |
| [E02-15](https://github.com/artyomsv/scrivener/issues/63) | Send 50 MB through nginx and Quarkus and prove that no file is written | agent | 215 | R |
| [E03-05](https://github.com/artyomsv/scrivener/issues/70) | Collect official samples and write the loader script | agent | 39 | R |
| [E03-01](https://github.com/artyomsv/scrivener/issues/66) | Open accounts at the AI providers and set a cost limit | **owner** | 39 | R |
| [E14-03](https://github.com/artyomsv/scrivener/issues/307) | Write the file name and CSV rules of the export | agent | 42 | G4 |
| [E15-01](https://github.com/artyomsv/scrivener/issues/318) | Choose the backup place and make the offline backup key | **owner** | 30 | G4 |
| [E10-25](https://github.com/artyomsv/scrivener/issues/252) | Decide the final host names of the app and of Keycloak (D6) | **owner** | 29 | G4 |
| [E18-01](https://github.com/artyomsv/scrivener/issues/393) | Decide if an import may finish after the vault locks (D14) | **owner** | 0 | G5 |
| [E30-25](https://github.com/artyomsv/scrivener/issues/658) | Choose the product name (D13) | **owner** | 29 | G8 |
| [E27-01](https://github.com/artyomsv/scrivener/issues/573) | Confirm the tax cases of the MVP (D7) and the fill guide (D5) | **owner** | 0 | G8 |
| [E31-10](https://github.com/artyomsv/scrivener/issues/683) | Choose the Swiss host and prove gVisor on a test node | **owner** | 31 | G9 |
| [E31-16](https://github.com/artyomsv/scrivener/issues/688) | Choose the alarm channel | **owner** | 22 | G9 |
| [E31-24](https://github.com/artyomsv/scrivener/issues/696) | Get the answers of a lawyer | **owner** | 22 | G9 |

## Order of all tasks

### G0

Prove the two things that can stop the project. Priority 1.

<details><summary>13 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 1 | [E05-01](https://github.com/artyomsv/scrivener/issues/83) | Prove that checkout works in the SHA-256 repository | S |
| 2 | [E01-02](https://github.com/artyomsv/scrivener/issues/38) | Build a static test page that makes a vault code and reads it again | M |
| 3 | [E01-01](https://github.com/artyomsv/scrivener/issues/37) | List the test devices for the vault code and choose the second device | S |
| 4 | [E01-03](https://github.com/artyomsv/scrivener/issues/39) | Fill in the vault code from a password app on a phone and a computer | S |
| 5 | [E01-09](https://github.com/artyomsv/scrivener/issues/45) | Prove that Tink opens values sealed to a derived key pair | M |
| 6 | [E01-04](https://github.com/artyomsv/scrivener/issues/40) | Test the vault code with other password apps and browsers | M |
| 7 | [E01-07](https://github.com/artyomsv/scrivener/issues/43) | Test strict CSP and Trusted Types with the vault code form and libraries | M |
| 8 | [E01-10](https://github.com/artyomsv/scrivener/issues/46) | Prove that browser and Java make the same key from one vault code | S |
| 9 | [E01-05](https://github.com/artyomsv/scrivener/issues/41) | Test if a password app replaces an old vault code with a new one | S |
| 10 | [E01-06](https://github.com/artyomsv/scrivener/issues/42) | Test the vault code with app.localhost, localhost and a certificate warning | S |
| 11 | [E01-08](https://github.com/artyomsv/scrivener/issues/44) | Read the printed recovery QR code with a phone and a laptop camera | S |
| 12 | [E01-11](https://github.com/artyomsv/scrivener/issues/47) | Write the record of spike 1 and the list of tested devices | S |
| 13 | [E01-12](https://github.com/artyomsv/scrivener/issues/48) | Confirm the vault code design with the record of spike 1 | S |

</details>

### G1

Each change is built and tested by itself. Priority 1.

<details><summary>67 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 14 | [E04-03](https://github.com/artyomsv/scrivener/issues/86) | Add the Gradle wrapper, settings and version catalogue | S |
| 15 | [E04-04](https://github.com/artyomsv/scrivener/issues/87) | Add the convention plugins for Java libraries and programs | M |
| 16 | [E05-20](https://github.com/artyomsv/scrivener/issues/90) | Prove the scan, build and release tools in the SHA-256 repository | M |
| 17 | [E04-06](https://github.com/artyomsv/scrivener/issues/89) | Add the four test tiers as a convention plugin | M |
| 18 | [E05-04](https://github.com/artyomsv/scrivener/issues/91) | Write the secret scan with own rules for private data | M |
| 19 | [E05-24](https://github.com/artyomsv/scrivener/issues/93) | Write the scripts for the job filter and the gate | S |
| 20 | [E05-02](https://github.com/artyomsv/scrivener/issues/97) | Write the scripts for format, lint and wrapper check | S |
| 21 | [E05-03](https://github.com/artyomsv/scrivener/issues/98) | Add ci.yml with the Java jobs and the gate job | M |
| 22 | [E05-05](https://github.com/artyomsv/scrivener/issues/92) | Add the file guard and the local hook | S |
| 23 | [E04-01](https://github.com/artyomsv/scrivener/issues/84) | Create the repository layout, AGENTS.md and docs/UNVERIFIED.md | S |
| 24 | [E04-08](https://github.com/artyomsv/scrivener/issues/101) | Create the arch module with its file reader and self-test frame | M |
| 25 | [E04-05](https://github.com/artyomsv/scrivener/issues/88) | Pin every dependency with hashes and lock files | S |
| 26 | [E05-25](https://github.com/artyomsv/scrivener/issues/94) | Add security.yml with one job that runs every scan | S |
| 27 | [E34-01](https://github.com/artyomsv/scrivener/issues/106) | Write the changelog fragment format and the command validate | M |
| 28 | [E05-07](https://github.com/artyomsv/scrivener/issues/96) | Scan dependencies and end each exception after 90 days | M |
| 29 | [E05-08](https://github.com/artyomsv/scrivener/issues/99) | Lint the workflows and pin every action | S |
| 30 | [E05-26](https://github.com/artyomsv/scrivener/issues/105) | Test the rules of all workflow files (T-ARC-27) | M |
| 31 | [E34-04](https://github.com/artyomsv/scrivener/issues/107) | Write the command gate for changed product files | S |
| 32 | [E05-06](https://github.com/artyomsv/scrivener/issues/95) | Add the Semgrep gate with own rules | S |
| 33 | [E05-12](https://github.com/artyomsv/scrivener/issues/102) | Configure Dependabot and the digest check for images | S |
| 34 | [E05-27](https://github.com/artyomsv/scrivener/issues/103) | Compare the GitHub settings with part 11 by a script | S |
| 35 | [E05-10](https://github.com/artyomsv/scrivener/issues/100) | Prove that no gate depends on a GitHub function, and check trusted runs | S |
| 36 | [E34-05](https://github.com/artyomsv/scrivener/issues/108) | Make the changelog gate a part of ci gate | S |
| 37 | [E05-18](https://github.com/artyomsv/scrivener/issues/104) | Set the repository rules on GitHub by hand (mode A) | S |
| 38 | [E05-30](https://github.com/artyomsv/scrivener/issues/109) | Switch the repository to pull requests with required checks (mode B) | S |
| 39 | [E04-07](https://github.com/artyomsv/scrivener/issues/110) | Create vault-service with only a health path | M |
| 40 | [E05-16](https://github.com/artyomsv/scrivener/issues/123) | Add the ui job with the composite action setup-node | S |
| 41 | [E07-02](https://github.com/artyomsv/scrivener/issues/124) | Create the ui project with Vite, React and strict TypeScript | S |
| 42 | [E04-10](https://github.com/artyomsv/scrivener/issues/112) | Force safe library versions and test all version pins | S |
| 43 | [E05-09](https://github.com/artyomsv/scrivener/issues/121) | Check the licences of all libraries | S |
| 44 | [E35-01](https://github.com/artyomsv/scrivener/issues/125) | Build all Java and UI outputs once with ci/build.sh | M |
| 45 | [E35-02](https://github.com/artyomsv/scrivener/issues/126) | Write thin Dockerfiles and the bake file for vault-service and web | M |
| 46 | [E06-03](https://github.com/artyomsv/scrivener/issues/136) | Write init.sh for certificates, secrets and the .env file | M |
| 47 | [E06-04](https://github.com/artyomsv/scrivener/issues/137) | Create the database roles and test them on PostgreSQL 18 | S |
| 48 | [E06-08](https://github.com/artyomsv/scrivener/issues/141) | Add the migrate command with the first two migrations | M |
| 49 | [E04-14](https://github.com/artyomsv/scrivener/issues/116) | Add SafeLog with its fixed events and field types | M |
| 50 | [E06-01](https://github.com/artyomsv/scrivener/issues/134) | Add the strict headers and server blocks to the web image | M |
| 51 | [E06-06](https://github.com/artyomsv/scrivener/issues/138) | Start PostgreSQL in the local stack with TLS and quiet logs | M |
| 52 | [E06-09](https://github.com/artyomsv/scrivener/issues/142) | Open two connection pools and check roles and schema at the start | M |
| 53 | [E05-14](https://github.com/artyomsv/scrivener/issues/127) | Set safe Java start options and check the image rules | M |
| 54 | [E06-07](https://github.com/artyomsv/scrivener/issues/139) | Start SeaweedFS in the local stack with TLS | S |
| 55 | [E06-02](https://github.com/artyomsv/scrivener/issues/135) | Forward /api through web without any file on disk | M |
| 56 | [E06-05](https://github.com/artyomsv/scrivener/issues/140) | Build the ops-tools image and the db-init service | S |
| 57 | [E06-10](https://github.com/artyomsv/scrivener/issues/143) | Check origin, proxies, Java options and log level at the start | S |
| 58 | [E06-11](https://github.com/artyomsv/scrivener/issues/144) | Check disk, swap and core dumps at the start | S |
| 59 | [E06-13](https://github.com/artyomsv/scrivener/issues/146) | Start web and vault-service in the stack and guard the compose file | M |
| 60 | [E06-14](https://github.com/artyomsv/scrivener/issues/147) | Write the Keycloak realm template and its test | M |
| 61 | [E33-01](https://github.com/artyomsv/scrivener/issues/164) | Create the project e2e with its projects and lint rules | M |
| 62 | [E07-04](https://github.com/artyomsv/scrivener/issues/153) | Set up Lingui with English and German and a check for missing keys | S |
| 63 | [E06-15](https://github.com/artyomsv/scrivener/issues/148) | Start Keycloak in the stack and test a login with a second factor | M |
| 64 | [E07-06](https://github.com/artyomsv/scrivener/issues/155) | Serve the UI from the web image and check the size budgets | M |
| 65 | [E33-02](https://github.com/artyomsv/scrivener/issues/165) | Add the listeners and the self-test pages of the browser frame | S |
| 66 | [E33-03](https://github.com/artyomsv/scrivener/issues/166) | Check test reports before each upload with report-guard.sh | S |
| 67 | [E33-04](https://github.com/artyomsv/scrivener/issues/167) | Run the browser frame in CI with the headless shell and the local CA | S |
| 68 | [E33-05](https://github.com/artyomsv/scrivener/issues/168) | Write the first browser tests against the real stack | M |
| 69 | [E34-02](https://github.com/artyomsv/scrivener/issues/176) | Add the commands new and next with the version rules | S |
| 70 | [E34-03](https://github.com/artyomsv/scrivener/issues/177) | Add the commands release, check-release and section | M |
| 71 | [E35-03](https://github.com/artyomsv/scrivener/issues/169) | Add images.yml for pull requests as one job from build to browser test | M |
| 72 | [E05-15](https://github.com/artyomsv/scrivener/issues/128) | Scan each image and write its parts list | S |
| 73 | [E36-01](https://github.com/artyomsv/scrivener/issues/178) | Define release.json with its schema and its writer | M |
| 74 | [E33-06](https://github.com/artyomsv/scrivener/issues/171) | Give each unstable test an owner and an end date | S |
| 75 | [E33-07](https://github.com/artyomsv/scrivener/issues/172) | Add nightly.yml as the full run with one job per area | M |
| 76 | [E35-09](https://github.com/artyomsv/scrivener/issues/174) | Compare the lists of files that need no image build (T-ARC-29) | S |
| 77 | [E36-02](https://github.com/artyomsv/scrivener/issues/179) | Verify a release with release-verify.sh | M |
| 78 | [E35-10](https://github.com/artyomsv/scrivener/issues/175) | Find the candidate of a commit with find-candidate.sh | M |
| 79 | [E33-08](https://github.com/artyomsv/scrivener/issues/173) | Raise one alarm issue for a red full run | S |
| 80 | [E36-04](https://github.com/artyomsv/scrivener/issues/180) | Add release.yml with the job check as a dry run | M |

</details>

### G2

You log in and unlock your vault. Priority 2.

<details><summary>74 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 81 | [E05-21](https://github.com/artyomsv/scrivener/issues/129) | Answer the open questions of part 11 | S |
| 82 | [E05-22](https://github.com/artyomsv/scrivener/issues/130) | Correct part 09, the README and the decisions with part 11 | M |
| 83 | [E05-28](https://github.com/artyomsv/scrivener/issues/132) | Watch the scheduled workflows with watch.yml | S |
| 84 | [E34-06](https://github.com/artyomsv/scrivener/issues/163) | Show the release version from a mounted file in GET /api/public-config | S |
| 85 | [E05-29](https://github.com/artyomsv/scrivener/issues/133) | Report the numbers of the pipeline each week | M |
| 86 | [E36-03](https://github.com/artyomsv/scrivener/issues/170) | Write the smoke test without a login and without data | S |
| 87 | [E05-23](https://github.com/artyomsv/scrivener/issues/131) | Correct parts 02, 03 and 10, and check the documents with a script | S |
| 88 | [E08-01](https://github.com/artyomsv/scrivener/issues/181) | Build the error format, request ID and response header filter | M |
| 89 | [E08-06](https://github.com/artyomsv/scrivener/issues/182) | Connect Quarkus to Keycloak: login, callback and logout | M |
| 90 | [E08-08](https://github.com/artyomsv/scrivener/issues/184) | Refuse changing requests from other sites with one CSRF filter | S |
| 91 | [E08-02](https://github.com/artyomsv/scrivener/issues/199) | Write the `Sql` helper with one transaction per block and the user inside | M |
| 92 | [E08-07](https://github.com/artyomsv/scrivener/issues/183) | Read `sub`, `sid` and `auth_time`, and answer `GET /api/me` | M |
| 93 | [E08-09](https://github.com/artyomsv/scrivener/issues/185) | Give each REST method a minimum state with `@Needs` and check it | M |
| 94 | [E08-03](https://github.com/artyomsv/scrivener/issues/200) | Add the table `vault.vault`, `may_access`, `VaultRef` and `VaultDao` | M |
| 95 | [E08-10](https://github.com/artyomsv/scrivener/issues/186) | Read JSON, numbers and pages strictly | S |
| 96 | [E04-17](https://github.com/artyomsv/scrivener/issues/119) | Add feature flags that are off by default and have an end date | S |
| 97 | [E08-11](https://github.com/artyomsv/scrivener/issues/187) | Make the OpenAPI file and serve GET /api/public-config | S |
| 98 | [E08-05](https://github.com/artyomsv/scrivener/issues/202) | Test the database wall alone with raw SQL as each role | M |
| 99 | [E08-13](https://github.com/artyomsv/scrivener/issues/204) | Build the two-user test frame and `isolation.yaml` | M |
| 100 | [E04-11](https://github.com/artyomsv/scrivener/issues/113) | Test the borders between the modules | M |
| 101 | [E09-02](https://github.com/artyomsv/scrivener/issues/208) | Write the fixed encoding `enc` and the list of labels | S |
| 102 | [E08-04](https://github.com/artyomsv/scrivener/issues/201) | Compare each database column with the list of readable fields | S |
| 103 | [E09-01](https://github.com/artyomsv/scrivener/issues/207) | Write `KeyBytes`, the only holder of key bytes | S |
| 104 | [E10-04](https://github.com/artyomsv/scrivener/issues/221) | Add idempotency keys for create requests | M |
| 105 | [E09-03](https://github.com/artyomsv/scrivener/issues/209) | Derive all keys with HKDF and the published labels | S |
| 106 | [E08-14](https://github.com/artyomsv/scrivener/issues/205) | Attack each route as another user (T-ISO-01, T-ISO-03) | M |
| 107 | [E10-01](https://github.com/artyomsv/scrivener/issues/218) | Add the tables for unlock methods, data keys and key change | M |
| 108 | [E09-04](https://github.com/artyomsv/scrivener/issues/210) | Lock and open small values with AES-256-GCM and typed contexts | M |
| 109 | [E10-03](https://github.com/artyomsv/scrivener/issues/220) | Add the access log table and AccessLogDao | S |
| 110 | [E10-07](https://github.com/artyomsv/scrivener/issues/229) | Write the rules of an unlock check as pure functions | M |
| 111 | [E09-10](https://github.com/artyomsv/scrivener/issues/216) | Calculate the check value of the method list | S |
| 112 | [E10-05](https://github.com/artyomsv/scrivener/issues/222) | Create and read the vault with POST and GET /api/vault | S |
| 113 | [E11-01](https://github.com/artyomsv/scrivener/issues/223) | Add the session tables and the SQL of the session sweep | S |
| 114 | [E10-02](https://github.com/artyomsv/scrivener/issues/219) | Add the padding frame and the record formats of the first records | M |
| 115 | [E11-02](https://github.com/artyomsv/scrivener/issues/224) | Hold open vaults in memory with OpenVaults | M |
| 116 | [E10-08](https://github.com/artyomsv/scrivener/issues/230) | Add the unlock check path and its states | M |
| 117 | [E09-05](https://github.com/artyomsv/scrivener/issues/211) | Make the method key pair with `DeriveKeyPair` of RFC 9180 | S |
| 118 | [E09-06](https://github.com/artyomsv/scrivener/issues/212) | Seal and unseal with HPKE suite 1 | M |
| 119 | [E11-03](https://github.com/artyomsv/scrivener/issues/225) | Create a vault session with its cookie and its locked key copy | M |
| 120 | [E10-09](https://github.com/artyomsv/scrivener/issues/231) | Store a new unlock method in state UNTESTED | M |
| 121 | [E10-10](https://github.com/artyomsv/scrivener/issues/232) | Enrol a method: make the vault key and seal it to the method | M |
| 122 | [E11-04](https://github.com/artyomsv/scrivener/issues/226) | Check the vault session on each request that needs an open vault | M |
| 123 | [E10-11](https://github.com/artyomsv/scrivener/issues/233) | Test a method and make the vault ACTIVE | S |
| 124 | [E11-05](https://github.com/artyomsv/scrivener/issues/244) | Open the vault again after a restart of the service | S |
| 125 | [E11-06](https://github.com/artyomsv/scrivener/issues/227) | End vault sessions: lock, lock everywhere, logout and sweep | M |
| 126 | [E11-08](https://github.com/artyomsv/scrivener/issues/245) | Unlock the vault with the vault code or the recovery key | M |
| 127 | [E07-07](https://github.com/artyomsv/scrivener/issues/156) | Add the brand tokens, self-hosted fonts and the theme switch | S |
| 128 | [E07-08](https://github.com/artyomsv/scrivener/issues/157) | Check token use and the contrast of all colour pairs in CI | S |
| 129 | [E07-09](https://github.com/artyomsv/scrivener/issues/158) | Build buttons, links, icons and the internal component page | S |
| 130 | [E07-03](https://github.com/artyomsv/scrivener/issues/152) | Add lint rules for imports and forbidden functions, with own tests | S |
| 131 | [E07-14](https://github.com/artyomsv/scrivener/issues/188) | Generate the TypeScript types and compare them in CI | S |
| 132 | [E07-15](https://github.com/artyomsv/scrivener/issues/189) | Write apiFetch and ApiError | S |
| 133 | [E07-13](https://github.com/artyomsv/scrivener/issues/162) | Build notices, loading states, menus and tabs | M |
| 134 | [E07-17](https://github.com/artyomsv/scrivener/issues/191) | Add query keys, retry rules and the central reactions to errors | S |
| 135 | [E07-18](https://github.com/artyomsv/scrivener/issues/192) | Write the texts for all error codes in both languages | S |
| 136 | [E07-19](https://github.com/artyomsv/scrivener/issues/193) | Add error boundaries and the error screens X1 to X6 | S |
| 137 | [E07-20](https://github.com/artyomsv/scrivener/issues/194) | Add the router, the guard and the return path, with page P32 | M |
| 138 | [E07-12](https://github.com/artyomsv/scrivener/issues/161) | Build Table, CardList and Pager | S |
| 139 | [E07-01](https://github.com/artyomsv/scrivener/issues/151) | Record the chosen layout: The Desk (D20) | S |
| 140 | [E07-21](https://github.com/artyomsv/scrivener/issues/195) | Build the shell with navigation, notice bar and vault state button | M |
| 141 | [E10-16](https://github.com/artyomsv/scrivener/issues/238) | Make, print-format and read the recovery key text in the browser | S |
| 142 | [E10-15](https://github.com/artyomsv/scrivener/issues/237) | Derive the unlock key in the browser | S |
| 143 | [E10-17](https://github.com/artyomsv/scrivener/issues/239) | Make and read the vault code in the browser without leaking it | M |
| 144 | [E07-23](https://github.com/artyomsv/scrivener/issues/197) | Build the privacy page P31 with version and date | S |
| 145 | [E10-12](https://github.com/artyomsv/scrivener/issues/234) | Save the label of an unlock method | S |
| 146 | [E10-06](https://github.com/artyomsv/scrivener/issues/228) | Let the user start the set-up again with restart: true | S |
| 147 | [E10-18](https://github.com/artyomsv/scrivener/issues/240) | Build P02 steps 1 and 2: privacy, show and save the vault code | S |
| 148 | [E10-19](https://github.com/artyomsv/scrivener/issues/241) | Build P02 step 3: test the vault code from an empty field | M |
| 149 | [E10-14](https://github.com/artyomsv/scrivener/issues/236) | Replace an untested recovery key during the set-up | M |
| 150 | [E10-20](https://github.com/artyomsv/scrivener/issues/242) | Build P02 step 4: show and print the recovery key | M |
| 151 | [E11-10](https://github.com/artyomsv/scrivener/issues/246) | Build P03: unlock with the vault code | M |
| 152 | [E10-21](https://github.com/artyomsv/scrivener/issues/243) | Build P02 steps 5 and 6: type the key and confirm the warning | M |
| 153 | [E07-22](https://github.com/artyomsv/scrivener/issues/196) | Build the welcome page P01 | S |
| 154 | [E10-22](https://github.com/artyomsv/scrivener/issues/247) | Let the user stop the set-up and continue later | S |

</details>

### G3

You upload, see and delete documents. Priority 2.

<details><summary>23 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 155 | [E12-01](https://github.com/artyomsv/scrivener/issues/262) | Build the object store client with streams | M |
| 156 | [E12-02](https://github.com/artyomsv/scrivener/issues/263) | Store locked objects in three steps | M |
| 157 | [E11-09](https://github.com/artyomsv/scrivener/issues/254) | Tell the browser what changed with GET /api/changes | M |
| 158 | [E12-04](https://github.com/artyomsv/scrivener/issues/265) | Add deletion tasks, DeletionRun and the delete list | M |
| 159 | [E09-08](https://github.com/artyomsv/scrivener/issues/214) | Lock and open large files as a stream | M |
| 160 | [E12-03](https://github.com/artyomsv/scrivener/issues/264) | Add the tables for uploads and documents | S |
| 161 | [E12-05](https://github.com/artyomsv/scrivener/issues/266) | Announce an upload with POST /api/uploads | M |
| 162 | [E12-06](https://github.com/artyomsv/scrivener/issues/267) | Lock the upload stream in memory while it runs | M |
| 163 | [E12-07](https://github.com/artyomsv/scrivener/issues/268) | Receive the file with PUT content and finish the upload | M |
| 164 | [E33-09](https://github.com/artyomsv/scrivener/issues/249) | Add users, login with a second factor and stored login to the frame | M |
| 165 | [E11-13](https://github.com/artyomsv/scrivener/issues/248) | Clear the page and all tabs at a lock | M |
| 166 | [E12-09](https://github.com/artyomsv/scrivener/issues/270) | Read uploads and documents, and list documents | M |
| 167 | [E33-10](https://github.com/artyomsv/scrivener/issues/250) | Add the vault code fixture to the browser frame | S |
| 168 | [E10-24](https://github.com/artyomsv/scrivener/issues/251) | Test the full first run in three browsers with the vault code | S |
| 169 | [E12-12](https://github.com/artyomsv/scrivener/issues/273) | Delete a document or an upload | M |
| 170 | [E33-11](https://github.com/artyomsv/scrivener/issues/277) | Add vault fixtures and the unlock path for Firefox and WebKit | M |
| 171 | [E33-12](https://github.com/artyomsv/scrivener/issues/278) | Start the main path test and the rule that makes it grow | S |
| 172 | [E12-10](https://github.com/artyomsv/scrivener/issues/271) | Rename a document | S |
| 173 | [E12-13](https://github.com/artyomsv/scrivener/issues/274) | Send files from the browser with progress | S |
| 174 | [E12-14](https://github.com/artyomsv/scrivener/issues/275) | Build the upload panel on P05 | M |
| 175 | [E12-11](https://github.com/artyomsv/scrivener/issues/272) | Download the unchanged original file | S |
| 176 | [E12-15](https://github.com/artyomsv/scrivener/issues/276) | Build the document list on P05 | M |
| 177 | [E12-16](https://github.com/artyomsv/scrivener/issues/279) | Build the dialog D-DELETE for documents and uploads | S |

</details>

### R

Prove reading and AI. Priority 2.

<details><summary>34 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 178 | [E02-01](https://github.com/artyomsv/scrivener/issues/49) | Make the TEST- pages, the known text and the hostile files | M |
| 179 | [E02-03](https://github.com/artyomsv/scrivener/issues/51) | Build a trial image with three OCR engines and pinned models | M |
| 180 | [E02-04](https://github.com/artyomsv/scrivener/issues/52) | Run all tools with the locked container settings and list each problem | M |
| 181 | [E02-02](https://github.com/artyomsv/scrivener/issues/50) | Print the TEST- pages and scan them again | S |
| 182 | [E02-06](https://github.com/artyomsv/scrivener/issues/54) | Measure OCR time and memory per page for the three engines | M |
| 183 | [E02-11](https://github.com/artyomsv/scrivener/issues/59) | Test the network walls and a trial probe on Docker | M |
| 184 | [E02-12](https://github.com/artyomsv/scrivener/issues/60) | Provide a k3s test node with gVisor | S |
| 185 | [E02-05](https://github.com/artyomsv/scrivener/issues/53) | Search disk, layers and logs for a marker after an OCR run | S |
| 186 | [E02-09](https://github.com/artyomsv/scrivener/issues/57) | Measure the virus scan with full signatures | S |
| 187 | [E02-07](https://github.com/artyomsv/scrivener/issues/55) | Count wrong digits per OCR engine on German scans | M |
| 188 | [E02-10](https://github.com/artyomsv/scrivener/issues/58) | Prove that Java and Python open each other's sealed and locked data | M |
| 189 | [E02-13](https://github.com/artyomsv/scrivener/issues/61) | Repeat time, marker and probe tests on k3s with and without gVisor | M |
| 190 | [E02-14](https://github.com/artyomsv/scrivener/issues/62) | Measure index size and opening time for 2,500 and 25,000 pages | M |
| 191 | [E02-15](https://github.com/artyomsv/scrivener/issues/63) | Send 50 MB through nginx and Quarkus and prove that no file is written | M |
| 192 | [E02-08](https://github.com/artyomsv/scrivener/issues/56) | Set the text layer rules and measure page image and text sizes | S |
| 193 | [E02-16](https://github.com/artyomsv/scrivener/issues/64) | Write the record of spike 2 and change the limits | M |
| 194 | [E02-17](https://github.com/artyomsv/scrivener/issues/65) | Decide if the OCR result is good enough or the stop sign applies | S |
| 195 | [E03-05](https://github.com/artyomsv/scrivener/issues/70) | Collect official samples and write the loader script | S |
| 196 | [E03-01](https://github.com/artyomsv/scrivener/issues/66) | Open accounts at the AI providers and set a cost limit | S |
| 197 | [E03-06](https://github.com/artyomsv/scrivener/issues/71) | Decide about real papers if the official samples are too few | S |
| 198 | [E03-02](https://github.com/artyomsv/scrivener/issues/67) | Send one request with one tool through a small proxy | M |
| 199 | [E03-07](https://github.com/artyomsv/scrivener/issues/72) | Write down the correct values by two people | M |
| 200 | [E03-08](https://github.com/artyomsv/scrivener/issues/73) | Write the question sets with and without a source, and the bad text set | M |
| 201 | [E03-04](https://github.com/artyomsv/scrivener/issues/69) | Test the answer schemas and write a profile per model | M |
| 202 | [E03-09](https://github.com/artyomsv/scrivener/issues/74) | Write the scoring program for the metrics | M |
| 203 | [E03-03](https://github.com/artyomsv/scrivener/issues/68) | Prove a loop with two turns and a tool result | S |
| 204 | [E03-12](https://github.com/artyomsv/scrivener/issues/77) | Build a small corpus with search for the question test | M |
| 205 | [E03-10](https://github.com/artyomsv/scrivener/issues/75) | Test the reading of values with text, image and both | M |
| 206 | [E03-13](https://github.com/artyomsv/scrivener/issues/78) | Test tax questions with citations and with no source | M |
| 207 | [E03-14](https://github.com/artyomsv/scrivener/issues/79) | Test bad text in papers before and after a small checker | M |
| 208 | [E03-11](https://github.com/artyomsv/scrivener/issues/76) | Compare the reading modes OPEN and TYPED | S |
| 209 | [E03-15](https://github.com/artyomsv/scrivener/issues/80) | Read the contract, storage time and price of the provider | S |
| 210 | [E03-16](https://github.com/artyomsv/scrivener/issues/81) | Write the record of spike 3 with total scores | S |
| 211 | [E03-17](https://github.com/artyomsv/scrivener/issues/82) | Decide the AI provider (D3) | S |

</details>

### G4

Safe enough for your real papers. Priority 3.

<details><summary>103 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 212 | [E13-01](https://github.com/artyomsv/scrivener/issues/283) | Start and pass a check for one named action | M |
| 213 | [E13-02](https://github.com/artyomsv/scrivener/issues/284) | Refuse an action without a passed fresh check with `@FreshCheck` | S |
| 214 | [E13-21](https://github.com/artyomsv/scrivener/issues/303) | Read and change the account settings on the server | S |
| 215 | [E13-16](https://github.com/artyomsv/scrivener/issues/298) | Ask Keycloak for a fresh login | S |
| 216 | [E14-07](https://github.com/artyomsv/scrivener/issues/312) | Accept, plan and cancel an account deletion | M |
| 217 | [E14-08](https://github.com/artyomsv/scrivener/issues/313) | Lock out the user and delete all keys of the account | M |
| 218 | [E13-07](https://github.com/artyomsv/scrivener/issues/289) | Take the new vault key into use in one transaction | M |
| 219 | [E14-09](https://github.com/artyomsv/scrivener/issues/314) | Delete objects and rows of the account | M |
| 220 | [E13-09](https://github.com/artyomsv/scrivener/issues/291) | Relock all data keys in batches with `KeyChangeRun` | M |
| 221 | [E15-09](https://github.com/artyomsv/scrivener/issues/326) | Write the SQL that runs after a restore | S |
| 222 | [E35-04](https://github.com/artyomsv/scrivener/issues/364) | Make the public packages on ghcr.io with the workflow token | S |
| 223 | [E35-05](https://github.com/artyomsv/scrivener/issues/365) | Check each image for secrets and private files before the push | S |
| 224 | [E13-08](https://github.com/artyomsv/scrivener/issues/290) | Start a replacement and remove an unfinished code or key | S |
| 225 | [E13-04](https://github.com/artyomsv/scrivener/issues/286) | Replace the vault code on the server | M |
| 226 | [E13-12](https://github.com/artyomsv/scrivener/issues/294) | Replace the recovery key on the server | M |
| 227 | [E13-10](https://github.com/artyomsv/scrivener/issues/292) | Break the key change at each database call (T-KEY-01) | M |
| 228 | [E13-11](https://github.com/artyomsv/scrivener/issues/293) | Test writes that cross a key change (T-KEY-03 to T-KEY-05) | S |
| 229 | [E17-20](https://github.com/artyomsv/scrivener/issues/381) | Create the Helm chart with namespaces and services | M |
| 230 | [E17-21](https://github.com/artyomsv/scrivener/issues/382) | Add bundled data services and network rules to the chart | M |
| 231 | [E17-22](https://github.com/artyomsv/scrivener/issues/383) | Check the chart rules with `render.sh` | S |
| 232 | [E04-02](https://github.com/artyomsv/scrivener/issues/85) | Write the first policy page: which control is where | S |
| 233 | [E15-02](https://github.com/artyomsv/scrivener/issues/319) | Prove that a database dump goes encrypted to S3 without a file | S |
| 234 | [E06-16](https://github.com/artyomsv/scrivener/issues/149) | Find the smallest Keycloak right that can delete a user | S |
| 235 | [E15-03](https://github.com/artyomsv/scrivener/issues/320) | Back up both databases as encrypted streams | M |
| 236 | [E14-10](https://github.com/artyomsv/scrivener/issues/315) | Delete the Keycloak user and write the delete list | M |
| 237 | [E07-11](https://github.com/artyomsv/scrivener/issues/160) | Build Dialog, AlertDialog and SidePanel with correct focus | S |
| 238 | [E15-04](https://github.com/artyomsv/scrivener/issues/321) | Copy new objects and the delete list to the backup place | M |
| 239 | [E13-03](https://github.com/artyomsv/scrivener/issues/285) | Build the dialog `D-FRESH-CHECK` | M |
| 240 | [E15-07](https://github.com/artyomsv/scrivener/issues/324) | Plan deletions from the delete list at each start | M |
| 241 | [E14-01](https://github.com/artyomsv/scrivener/issues/306) | Plan an export and return its parts | M |
| 242 | [E15-05](https://github.com/artyomsv/scrivener/issues/322) | Add retention, read-back and the backup status file | S |
| 243 | [E14-03](https://github.com/artyomsv/scrivener/issues/307) | Write the file name and CSV rules of the export | S |
| 244 | [E36-09](https://github.com/artyomsv/scrivener/issues/388) | Make the chart ready for a release by digest | M |
| 245 | [E13-05](https://github.com/artyomsv/scrivener/issues/287) | Show the vault code and the recovery key on page P23 | M |
| 246 | [E14-02](https://github.com/artyomsv/scrivener/issues/308) | Stream one export part as a ZIP file | M |
| 247 | [E15-10](https://github.com/artyomsv/scrivener/issues/327) | Write the restore script and runbooks R02 and R03 | M |
| 248 | [E36-10](https://github.com/artyomsv/scrivener/issues/389) | Add cluster.yml with one gate job that installs the chart on kind | M |
| 249 | [E15-08](https://github.com/artyomsv/scrivener/issues/325) | Refuse a removed unlock method after a restore | M |
| 250 | [E14-06](https://github.com/artyomsv/scrivener/issues/311) | Build the export page P26 | M |
| 251 | [E15-11](https://github.com/artyomsv/scrivener/issues/328) | Check the restored system before it opens | S |
| 252 | [E35-06](https://github.com/artyomsv/scrivener/issues/660) | Build on master once and push the images by digest | M |
| 253 | [E15-12](https://github.com/artyomsv/scrivener/issues/329) | Run the full restore test each night | M |
| 254 | [E36-08](https://github.com/artyomsv/scrivener/issues/665) | Calculate the way back from the Flyway files | M |
| 255 | [E35-07](https://github.com/artyomsv/scrivener/issues/661) | Scan and test the pushed digests and write candidate.json | M |
| 256 | [E14-12](https://github.com/artyomsv/scrivener/issues/317) | Build the account page P27 | M |
| 257 | [E36-06](https://github.com/artyomsv/scrivener/issues/663) | Write release-pr.sh, release-tag.sh and the runbook "Make a release" | M |
| 258 | [E36-05](https://github.com/artyomsv/scrivener/issues/662) | Make the release key and the environment release | S |
| 259 | [E36-11](https://github.com/artyomsv/scrivener/issues/666) | Test the update and each way back on kind in the full run | M |
| 260 | [E36-07](https://github.com/artyomsv/scrivener/issues/664) | Publish the signed release | M |
| 261 | [E13-19](https://github.com/artyomsv/scrivener/issues/301) | Delete old access log lines each day | S |
| 262 | [E33-13](https://github.com/artyomsv/scrivener/issues/659) | Write the browser set for the stage test | M |
| 263 | [E36-12](https://github.com/artyomsv/scrivener/issues/667) | Write runbook R10 and the rules for a deployment | S |
| 264 | [E15-01](https://github.com/artyomsv/scrivener/issues/318) | Choose the backup place and make the offline backup key | S |
| 265 | [E15-13](https://github.com/artyomsv/scrivener/issues/330) | Delete old objects and old delete list files each day | S |
| 266 | [E10-25](https://github.com/artyomsv/scrivener/issues/252) | Decide the final host names of the app and of Keycloak (D6) | S |
| 267 | [E36-13](https://github.com/artyomsv/scrivener/issues/668) | Hand the first signed release over to the deployment | S |
| 268 | [E13-17](https://github.com/artyomsv/scrivener/issues/299) | Serve the own access log and write `LOGIN` and `LOGOUT` | M |
| 269 | [E15-14](https://github.com/artyomsv/scrivener/issues/331) | Delete objects without a row, with a brake | S |
| 270 | [E14-11](https://github.com/artyomsv/scrivener/issues/316) | Test the account deletion with a stop after each step | M |
| 271 | [E04-13](https://github.com/artyomsv/scrivener/issues/115) | Compare each requirement with its tests | M |
| 272 | [E12-18](https://github.com/artyomsv/scrivener/issues/281) | Write the marker search program with its positive control | M |
| 273 | [E11-07](https://github.com/artyomsv/scrivener/issues/253) | List vault sessions, end one, and extend the idle time | S |
| 274 | [E07-24](https://github.com/artyomsv/scrivener/issues/198) | Add the shared accessibility test for pages | S |
| 275 | [E11-17](https://github.com/artyomsv/scrivener/issues/260) | Try to open the first vault records with all server secrets | S |
| 276 | [E15-06](https://github.com/artyomsv/scrivener/issues/323) | Test the backup and search it for readable content | S |
| 277 | [E07-10](https://github.com/artyomsv/scrivener/issues/159) | Build the base form fields | M |
| 278 | [E11-14](https://github.com/artyomsv/scrivener/issues/257) | Build the polling loop and the rule for user activity in the browser | S |
| 279 | [E11-11](https://github.com/artyomsv/scrivener/issues/255) | Build P03: unlock with the recovery key and offer new keys | S |
| 280 | [E11-15](https://github.com/artyomsv/scrivener/issues/258) | Build the dialog D-LOCK-WARNING and the lock state button | S |
| 281 | [E13-14](https://github.com/artyomsv/scrivener/issues/296) | Make a new recovery key on page P23 | M |
| 282 | [E11-18](https://github.com/artyomsv/scrivener/issues/261) | Try the unlock on your own devices (T-MAN-01) | S |
| 283 | [E14-04](https://github.com/artyomsv/scrivener/issues/309) | Add README, document table and access log to part 1 | S |
| 284 | [E12-17](https://github.com/artyomsv/scrivener/issues/280) | Build the first form of the home page P04 | S |
| 285 | [E13-06](https://github.com/artyomsv/scrivener/issues/288) | Make a new vault code on page P23 | M |
| 286 | [E13-18](https://github.com/artyomsv/scrivener/issues/300) | Show the access log on page P21 | S |
| 287 | [E14-05](https://github.com/artyomsv/scrivener/issues/310) | Test the export with a program that does not know the app | S |
| 288 | [E15-15](https://github.com/artyomsv/scrivener/issues/332) | Restore a backup on another machine by the runbook | S |
| 289 | [E10-13](https://github.com/artyomsv/scrivener/issues/235) | Save the vault name and the persons of the household | S |
| 290 | [E08-15](https://github.com/artyomsv/scrivener/issues/206) | Test the login against a real Keycloak container | M |
| 291 | [E12-08](https://github.com/artyomsv/scrivener/issues/269) | Delete uploads that were never finished | S |
| 292 | [E04-15](https://github.com/artyomsv/scrivener/issues/117) | Drop the text of foreign library log messages after the start | M |
| 293 | [E04-16](https://github.com/artyomsv/scrivener/issues/118) | Test that code uses only the names of the shared contracts | M |
| 294 | [E04-18](https://github.com/artyomsv/scrivener/issues/120) | Write the script that makes the TEST- files | M |
| 295 | [E11-16](https://github.com/artyomsv/scrivener/issues/259) | Test sessions, cookies and the request rules | M |
| 296 | [E12-19](https://github.com/artyomsv/scrivener/issues/282) | Prove that no readable file touches a disk | M |
| 297 | [E13-13](https://github.com/artyomsv/scrivener/issues/295) | Show the progress of a key change on page P23 | M |
| 298 | [E13-22](https://github.com/artyomsv/scrivener/issues/304) | Build page P22 with profile, language, theme and household | M |
| 299 | [E04-09](https://github.com/artyomsv/scrivener/issues/111) | Add the rules for test tiers and top-level names | S |
| 300 | [E04-12](https://github.com/artyomsv/scrivener/issues/114) | Test the code style rules that no formatter checks | S |
| 301 | [E05-11](https://github.com/artyomsv/scrivener/issues/122) | Add CodeQL while the repository is public | S |
| 302 | [E06-12](https://github.com/artyomsv/scrivener/issues/145) | Allow only one working vault-service with an instance lock | S |
| 303 | [E06-17](https://github.com/artyomsv/scrivener/issues/150) | Test every TLS connection of the local stack | S |
| 304 | [E07-05](https://github.com/artyomsv/scrivener/issues/154) | Write the Swiss formatters for money, date, time, percent and size | S |
| 305 | [E07-16](https://github.com/artyomsv/scrivener/issues/190) | Write the shared form hook useRecordForm | S |
| 306 | [E08-12](https://github.com/artyomsv/scrivener/issues/203) | Limit the request rate per user | S |
| 307 | [E09-07](https://github.com/artyomsv/scrivener/issues/213) | Change each bound field and see that nothing opens (T-CRY-04) | S |
| 308 | [E09-09](https://github.com/artyomsv/scrivener/issues/215) | Refuse streams that are cut, extended or have swapped parts | S |
| 309 | [E09-11](https://github.com/artyomsv/scrivener/issues/217) | Forbid keys as text and Tink types in the interface of `vault-crypto` | S |
| 310 | [E11-12](https://github.com/artyomsv/scrivener/issues/256) | Scan the printed QR code on P02 and P03 | S |
| 311 | [E13-15](https://github.com/artyomsv/scrivener/issues/297) | End the vault sessions after a back-channel logout of Keycloak | S |
| 312 | [E13-20](https://github.com/artyomsv/scrivener/issues/302) | Show and end open vault sessions on page P24 | S |
| 313 | [E13-23](https://github.com/artyomsv/scrivener/issues/305) | Prove that a record copied to another vault does not open | S |
| 314 | [E34-07](https://github.com/artyomsv/scrivener/issues/725) | Put the changelog rule into the local hook and the team rules | S |

</details>

### G5

The app reads and finds your papers. Priority 3.

<details><summary>89 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 315 | [E16-04](https://github.com/artyomsv/scrivener/issues/336) | Create the tables for consents and the AI month | S |
| 316 | [E16-05](https://github.com/artyomsv/scrivener/issues/337) | Create the job tables and their DAO classes | M |
| 317 | [E16-07](https://github.com/artyomsv/scrivener/issues/339) | Build the job state changes and the end of an attempt | M |
| 318 | [E16-08](https://github.com/artyomsv/scrivener/issues/340) | Give a job to a runner with the two-step claim | M |
| 319 | [E16-11](https://github.com/artyomsv/scrivener/issues/343) | Prove the internal listener on port 8444 | M |
| 320 | [E16-01](https://github.com/artyomsv/scrivener/issues/333) | Create `job-contract` with types, states, codes and limits | S |
| 321 | [E16-09](https://github.com/artyomsv/scrivener/issues/341) | Build the lease, the heartbeat and `LeaseSweep` | S |
| 322 | [E16-12](https://github.com/artyomsv/scrivener/issues/344) | Add the job paths of the runner with the Keycloak role | S |
| 323 | [E17-05](https://github.com/artyomsv/scrivener/issues/362) | Write the gateway server with strict routes and limits | M |
| 324 | [E16-13](https://github.com/artyomsv/scrivener/issues/345) | Store the sign of life of each runner | S |
| 325 | [E16-14](https://github.com/artyomsv/scrivener/issues/346) | Create `sandbox-api` with a contract test and a fake arm | S |
| 326 | [E35-08](https://github.com/artyomsv/scrivener/issues/366) | Add bases.yml for the weekly base images | M |
| 327 | [E16-03](https://github.com/artyomsv/scrivener/issues/335) | Add job packet sealing and result keys to `vault-crypto` | M |
| 328 | [E16-15](https://github.com/artyomsv/scrivener/issues/347) | Build the runner that takes and finishes units | M |
| 329 | [E17-06](https://github.com/artyomsv/scrivener/issues/363) | Pass the job calls from the gateway to the service | S |
| 330 | [E16-02](https://github.com/artyomsv/scrivener/issues/334) | Write the JSON schemas for the `SCAN` packet and result | S |
| 331 | [E35-13](https://github.com/artyomsv/scrivener/issues/367) | Add base-jlink for gateway and agent | S |
| 332 | [E17-11](https://github.com/artyomsv/scrivener/issues/372) | Create the `docproc` image with the job channel | M |
| 333 | [E17-07](https://github.com/artyomsv/scrivener/issues/368) | Build the images of gateway and runner | S |
| 334 | [E16-10](https://github.com/artyomsv/scrivener/issues/342) | Move jobs when a vault is locked, opened or restarted | M |
| 335 | [E17-14](https://github.com/artyomsv/scrivener/issues/375) | Load virus signatures once a day | S |
| 336 | [E17-08](https://github.com/artyomsv/scrivener/issues/369) | Give the sealed packet to the sandbox | M |
| 337 | [E17-01](https://github.com/artyomsv/scrivener/issues/358) | Start one hardened container with the Docker arm | M |
| 338 | [E16-17](https://github.com/artyomsv/scrivener/issues/349) | Build the frame of the result intake | M |
| 339 | [E17-15](https://github.com/artyomsv/scrivener/issues/376) | Scan a file for viruses in `docproc` | S |
| 340 | [E17-16](https://github.com/artyomsv/scrivener/issues/377) | Check type, pages and text layer in `docproc` | M |
| 341 | [E17-03](https://github.com/artyomsv/scrivener/issues/360) | Create the closed Docker networks of a unit | S |
| 342 | [E17-09](https://github.com/artyomsv/scrivener/issues/370) | Stream inputs and outputs of a job | M |
| 343 | [E16-18](https://github.com/artyomsv/scrivener/issues/350) | Repeat a broken intake and handle failed jobs | M |
| 344 | [E17-04](https://github.com/artyomsv/scrivener/issues/361) | Prove the network walls with `sandbox-probe` | M |
| 345 | [E18-03](https://github.com/artyomsv/scrivener/issues/395) | Define the OCR packet, OCR result and page set schemas | S |
| 346 | [E18-04](https://github.com/artyomsv/scrivener/issues/396) | Read pages with a usable text layer in docproc | M |
| 347 | [E17-10](https://github.com/artyomsv/scrivener/issues/371) | Accept the result or the failure of a job | S |
| 348 | [E17-02](https://github.com/artyomsv/scrivener/issues/359) | Give the gateway its secrets on standard input | S |
| 349 | [E17-13](https://github.com/artyomsv/scrivener/issues/374) | Send a file through a full unit and back | S |
| 350 | [E18-02](https://github.com/artyomsv/scrivener/issues/394) | Add the table vault.page_set with its DAO and record format | S |
| 351 | [E18-07](https://github.com/artyomsv/scrivener/issues/399) | Take in OCR results with all checks | M |
| 352 | [E17-17](https://github.com/artyomsv/scrivener/issues/378) | Start `SCAN` after an upload and take in its result | M |
| 353 | [E16-06](https://github.com/artyomsv/scrivener/issues/338) | Create jobs inside the transaction of the caller | S |
| 354 | [E18-06](https://github.com/artyomsv/scrivener/issues/398) | Make page images in docproc | M |
| 355 | [E19-01](https://github.com/artyomsv/scrivener/issues/409) | Create module text-index with the fold and its position map | S |
| 356 | [E17-24](https://github.com/artyomsv/scrivener/issues/385) | Add runner and sandbox namespace to the chart | M |
| 356a | [1087](https://github.com/artyomsv/scrivener/issues/1087) | Find a page that would miss a part of the paper. The next task needs it | M |
| 357 | [E18-08](https://github.com/artyomsv/scrivener/issues/400) | Add the OCR engine for pictures and scanned pages | M |
| 358 | [E18-10](https://github.com/artyomsv/scrivener/issues/402) | Chain SCAN, several OCR jobs and the end of the reading | M |
| 359 | [E19-02](https://github.com/artyomsv/scrivener/issues/410) | Build the index chains word, stem, part and number | S |
| 360 | [E17-25](https://github.com/artyomsv/scrivener/issues/386) | Create and destroy a unit on Kubernetes | M |
| 361 | [E19-05](https://github.com/artyomsv/scrivener/issues/413) | Build VaultIndex in memory with the document catalogue | M |
| 362 | [E19-06](https://github.com/artyomsv/scrivener/issues/414) | Update the index after each commit and before the change feed | S |
| 363 | [E19-13](https://github.com/artyomsv/scrivener/issues/421) | Add filters, sort and counts to POST /api/documents/query | M |
| 364 | [E19-03](https://github.com/artyomsv/scrivener/issues/411) | Build the search query from the text of the user | S |
| 365 | [E19-04](https://github.com/artyomsv/scrivener/issues/412) | Write HitFinder to mark the exact places of a hit | S |
| 366 | [E19-14](https://github.com/artyomsv/scrivener/issues/422) | Add POST /api/search with grouped hits | M |
| 367 | [E18-11](https://github.com/artyomsv/scrivener/issues/403) | Serve the page image and the page text | S |
| 368 | [E18-13](https://github.com/artyomsv/scrivener/issues/405) | Build the PageViewer component | M |
| 369 | [E18-12](https://github.com/artyomsv/scrivener/issues/404) | Repeat a reading and keep the reason of a failure | S |
| 370 | [E18-14](https://github.com/artyomsv/scrivener/issues/406) | Build page P06 with viewer and original download | M |
| 371 | [E16-16](https://github.com/artyomsv/scrivener/issues/348) | Make the runner end lost units by itself | S |
| 372 | [E17-18](https://github.com/artyomsv/scrivener/issues/379) | Run the sandbox contract test on real Docker | M |
| 373 | [E17-26](https://github.com/artyomsv/scrivener/issues/387) | Refuse a cluster with wrong rights or rules | S |
| 374 | [E17-27](https://github.com/artyomsv/scrivener/issues/390) | Add the walls and one scan to the cluster gate | M |
| 375 | [E17-28](https://github.com/artyomsv/scrivener/issues/391) | Block the runner on a cluster without network rules | S |
| 376 | [E17-29](https://github.com/artyomsv/scrivener/issues/392) | Run the sandbox with gVisor on the k3s test cluster | M |
| 377 | [E16-23](https://github.com/artyomsv/scrivener/issues/355) | Build the operator data paths | M |
| 378 | [E17-23](https://github.com/artyomsv/scrivener/issues/384) | Add the daily backup and log clean-up jobs to the chart | S |
| 379 | [E19-07](https://github.com/artyomsv/scrivener/issues/415) | Add the table index_snapshot with its DAO | S |
| 380 | [E19-08](https://github.com/artyomsv/scrivener/issues/416) | Write IndexSave to store only new index files, locked | M |
| 381 | [E16-25](https://github.com/artyomsv/scrivener/issues/357) | Add metrics without user data | M |
| 382 | [E19-10](https://github.com/artyomsv/scrivener/issues/418) | Open the snapshot at unlock and catch up with changed records | M |
| 383 | [E19-11](https://github.com/artyomsv/scrivener/issues/419) | Rebuild a missing, damaged or old index | S |
| 384 | [E16-24](https://github.com/artyomsv/scrivener/issues/356) | Build the operator page P30 | S |
| 385 | [E17-19](https://github.com/artyomsv/scrivener/issues/380) | Search for traces of a document after a job | M |
| 386 | [E16-19](https://github.com/artyomsv/scrivener/issues/351) | Add the paths to list and stop jobs | M |
| 387 | [E19-12](https://github.com/artyomsv/scrivener/issues/420) | Enforce the memory limits of one index and of all open indexes | S |
| 388 | [E19-15](https://github.com/artyomsv/scrivener/issues/423) | Add filters, sort and counts to the document list P05 | M |
| 389 | [E16-20](https://github.com/artyomsv/scrivener/issues/352) | Add the path to run a failed job again | S |
| 390 | [E16-22](https://github.com/artyomsv/scrivener/issues/354) | Show job states and tasks in P04, P05 and P21 | M |
| 391 | [E19-16](https://github.com/artyomsv/scrivener/issues/424) | Build the search page P08 | M |
| 392 | [E35-12](https://github.com/artyomsv/scrivener/issues/727) | Use the digest of an unchanged image again | M |
| 393 | [E35-14](https://github.com/artyomsv/scrivener/issues/728) | Add docproc-base with three independent layers | M |
| 394 | [E16-21](https://github.com/artyomsv/scrivener/issues/353) | Delete finished job rows after 30 days | S |
| 395 | [E17-12](https://github.com/artyomsv/scrivener/issues/373) | Add the docproc job with Ruff, mypy and pytest | S |
| 396 | [E18-01](https://github.com/artyomsv/scrivener/issues/393) | Decide if an import may finish after the vault locks (D14) | S |
| 397 | [E18-05](https://github.com/artyomsv/scrivener/issues/397) | Prove equal word positions in Python, Java and TypeScript | S |
| 398 | [E18-09](https://github.com/artyomsv/scrivener/issues/401) | Keep an OCR job alive when one page fails | S |
| 399 | [E18-15](https://github.com/artyomsv/scrivener/issues/407) | Show a time estimate for a large import | S |
| 400 | [E18-16](https://github.com/artyomsv/scrivener/issues/408) | Measure the reading speed on the reference machine | S |
| 401 | [E19-09](https://github.com/artyomsv/scrivener/issues/417) | Save the index at the lock with prepared data keys | S |
| 402 | [E19-17](https://github.com/artyomsv/scrivener/issues/425) | Mark search hits on the page picture in P06 | S |
| 403 | [E35-11](https://github.com/artyomsv/scrivener/issues/726) | Remove old digests with registry-clean.sh | S |

</details>

### G6

The AI finds values and you check them. Priority 3.

<details><summary>61 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 404 | [E20-02](https://github.com/artyomsv/scrivener/issues/427) | Load the provider and price list with start-up checks | M |
| 405 | [E20-11](https://github.com/artyomsv/scrivener/issues/436) | Write the fake AI provider for tests | S |
| 406 | [E20-04](https://github.com/artyomsv/scrivener/issues/429) | Store and compare consents | M |
| 407 | [E20-12](https://github.com/artyomsv/scrivener/issues/437) | Read AI requests in the gateway with a strict schema | M |
| 408 | [E20-06](https://github.com/artyomsv/scrivener/issues/431) | Check the consent at creation, claim and packet | S |
| 409 | [E21-01](https://github.com/artyomsv/scrivener/issues/446) | Create the module pack-api with the interface of a pack | S |
| 410 | [E20-08](https://github.com/artyomsv/scrivener/issues/433) | Reserve the AI budget in the claim | M |
| 411 | [E20-13](https://github.com/artyomsv/scrivener/issues/438) | Send a new AI request and write a new answer | M |
| 412 | [E21-02](https://github.com/artyomsv/scrivener/issues/447) | Find the enabled packs at the start of the service | S |
| 413 | [E21-03](https://github.com/artyomsv/scrivener/issues/448) | Add a TEST- pack for reading and check its answer schema | S |
| 414 | [E20-15](https://github.com/artyomsv/scrivener/issues/440) | Give the AI key and address only to the gateway of unit B | M |
| 415 | [E20-14](https://github.com/artyomsv/scrivener/issues/439) | Count tokens and stop at the job budget | M |
| 416 | [E21-10](https://github.com/artyomsv/scrivener/issues/455) | Define the EXTRACT contract and build its packet | M |
| 417 | [E21-04](https://github.com/artyomsv/scrivener/issues/449) | Add the table vault.value_set with its DAO and record format | S |
| 418 | [E21-05](https://github.com/artyomsv/scrivener/issues/450) | Write the parser for amounts, dates and numbers | S |
| 419 | [E20-16](https://github.com/artyomsv/scrivener/issues/441) | Write AiClient and the chat completions client | M |
| 420 | [E21-11](https://github.com/artyomsv/scrivener/issues/456) | Build the agent image and its job start | M |
| 421 | [E21-06](https://github.com/artyomsv/scrivener/issues/451) | Change values by hand: add, confirm, correct, dismiss, restore | M |
| 422 | [E21-13](https://github.com/artyomsv/scrivener/issues/458) | Find the quote on the page and set the state of a value | M |
| 423 | [E20-09](https://github.com/artyomsv/scrivener/issues/434) | Settle the cost of each attempt once | M |
| 424 | [E21-08](https://github.com/artyomsv/scrivener/issues/453) | Check type, year, person and issuer like a value | S |
| 425 | [E21-12](https://github.com/artyomsv/scrivener/issues/457) | Read values in the mode TYPED | M |
| 426 | [E21-15](https://github.com/artyomsv/scrivener/issues/460) | Match a new reading with the old values | M |
| 427 | [E20-10](https://github.com/artyomsv/scrivener/issues/435) | Show the AI use of the month | S |
| 428 | [E21-14](https://github.com/artyomsv/scrivener/issues/459) | Take in type, year, person and issuer | S |
| 429 | [E21-16](https://github.com/artyomsv/scrivener/issues/461) | Take in EXTRACT results and start a reading again | M |
| 430 | [E22-10](https://github.com/artyomsv/scrivener/issues/481) | Find the same file at the end of an upload | S |
| 431 | [E22-11](https://github.com/artyomsv/scrivener/issues/482) | Find the same paper by type, issuer and key fields | S |
| 432 | [E21-07](https://github.com/artyomsv/scrivener/issues/452) | Add the value paths and the history | M |
| 433 | [E22-12](https://github.com/artyomsv/scrivener/issues/483) | Add the duplicate decision path | S |
| 434 | [E21-19](https://github.com/artyomsv/scrivener/issues/464) | Add the pack registry of the web app | S |
| 435 | [E21-20](https://github.com/artyomsv/scrivener/issues/465) | Show details and values on P06 | M |
| 436 | [E20-05](https://github.com/artyomsv/scrivener/issues/430) | Add the paths to give, list and take back a consent | S |
| 437 | [E20-03](https://github.com/artyomsv/scrivener/issues/428) | Serve the provider list | S |
| 438 | [E20-17](https://github.com/artyomsv/scrivener/issues/442) | Build the consent dialog D-AI-CONSENT | M |
| 439 | [E33-14](https://github.com/artyomsv/scrivener/issues/444) | Add the fake AI server and its CA to the test stack | M |
| 440 | [E21-21](https://github.com/artyomsv/scrivener/issues/466) | Correct and add values on P06 | M |
| 441 | [E20-18](https://github.com/artyomsv/scrivener/issues/443) | Build page P25 with provider and consents | S |
| 442 | [E21-22](https://github.com/artyomsv/scrivener/issues/467) | Save changes in order and solve conflicts on P06 | M |
| 443 | [E20-19](https://github.com/artyomsv/scrivener/issues/445) | Show AI cost and limit on P25 and P04 | S |
| 444 | [E21-17](https://github.com/artyomsv/scrivener/issues/462) | Read values when the type is not known (mode OPEN) | S |
| 445 | [E21-23](https://github.com/artyomsv/scrivener/issues/468) | Check values with the keyboard only | S |
| 446 | [E21-18](https://github.com/artyomsv/scrivener/issues/463) | Handle long documents and page images | S |
| 447 | [E21-24](https://github.com/artyomsv/scrivener/issues/469) | Show value history and reading states on P06 | S |
| 448 | [E22-01](https://github.com/artyomsv/scrivener/issues/472) | Add the table split_plan with its DAO | S |
| 449 | [E22-02](https://github.com/artyomsv/scrivener/issues/473) | Add the range rules and GET split-plan | S |
| 450 | [E22-03](https://github.com/artyomsv/scrivener/issues/474) | Add the split decision in one transaction | M |
| 451 | [E22-07](https://github.com/artyomsv/scrivener/issues/478) | Add the SPLIT call to the agent image | M |
| 452 | [E22-05](https://github.com/artyomsv/scrivener/issues/476) | Build the split page P07 with cuts by hand | M |
| 453 | [E22-04](https://github.com/artyomsv/scrivener/issues/475) | Refuse a second split when a value is checked or frozen | S |
| 454 | [E22-08](https://github.com/artyomsv/scrivener/issues/479) | Create the SPLIT job after OCR and take its proposal in | M |
| 455 | [E22-06](https://github.com/artyomsv/scrivener/issues/477) | Add all states and the large page view to P07 | S |
| 456 | [E22-09](https://github.com/artyomsv/scrivener/issues/480) | Show the AI proposal on P07 and the open decision on P04 and P05 | S |
| 457 | [E21-26](https://github.com/artyomsv/scrivener/issues/471) | Add page text and values to the export | S |
| 458 | [E22-13](https://github.com/artyomsv/scrivener/issues/484) | Add the duplicate bar to P06 and the mark to P05 | M |
| 459 | [E21-09](https://github.com/artyomsv/scrivener/issues/454) | Return the same paper of other years with a document | S |
| 460 | [E20-01](https://github.com/artyomsv/scrivener/issues/426) | Open the provider account and collect the facts for the configuration | S |
| 461 | [E20-07](https://github.com/artyomsv/scrivener/issues/432) | Cancel AI jobs when a consent is taken back | S |
| 462 | [E21-25](https://github.com/artyomsv/scrivener/issues/470) | Show other years and the value of the year before on P06 | S |
| 463 | [E22-14](https://github.com/artyomsv/scrivener/issues/485) | Test split and duplicates on the running stack | S |
| 464 | [E33-15](https://github.com/artyomsv/scrivener/issues/724) | Make pictures that show the reference next to the built page | S |

</details>

### G7

The analyst answers with sources. Priority 3.

<details><summary>87 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 465 | [E23-02](https://github.com/artyomsv/scrivener/issues/487) | Add the corpus tables with their DAOs | M |
| 466 | [E23-01](https://github.com/artyomsv/scrivener/issues/486) | Name the person who approves official sources (D8) | S |
| 467 | [E23-04](https://github.com/artyomsv/scrivener/issues/489) | Add the editor paths for sources and versions | M |
| 468 | [E23-03](https://github.com/artyomsv/scrivener/issues/488) | Write the offline command docproc corpus-text | S |
| 469 | [E23-05](https://github.com/artyomsv/scrivener/issues/490) | Upload the official file and its text | M |
| 470 | [E23-06](https://github.com/artyomsv/scrivener/issues/491) | Write PassageSplitter in text-index | S |
| 471 | [E23-07](https://github.com/artyomsv/scrivener/issues/492) | Write the signature for versions and releases | M |
| 472 | [E23-08](https://github.com/artyomsv/scrivener/issues/493) | Write the release bundle | S |
| 473 | [E23-09](https://github.com/artyomsv/scrivener/issues/494) | Approve a version and make a signed release | M |
| 474 | [E24-04](https://github.com/artyomsv/scrivener/issues/508) | Define the five tools and the agent result in job-contract | S |
| 475 | [E24-06](https://github.com/artyomsv/scrivener/issues/509) | Read the run context in the sandbox and make short names | M |
| 476 | [E23-13](https://github.com/artyomsv/scrivener/issues/498) | Show which years are covered by sources | S |
| 477 | [E24-01](https://github.com/artyomsv/scrivener/issues/506) | Add the tables for runs, proposals and open questions, and AgentRunDao | M |
| 478 | [E24-02](https://github.com/artyomsv/scrivener/issues/507) | Write QuoteNormaliser in text-index | S |
| 479 | [E24-16](https://github.com/artyomsv/scrivener/issues/521) | Add the preview of a question | M |
| 480 | [E24-03](https://github.com/artyomsv/scrivener/issues/510) | Build the corpus index of a run and the tool search_corpus | M |
| 481 | [E24-17](https://github.com/artyomsv/scrivener/issues/522) | Start a run with the approved documents | M |
| 482 | [E23-14](https://github.com/artyomsv/scrivener/issues/499) | Let users read approved sources | S |
| 483 | [E24-05](https://github.com/artyomsv/scrivener/issues/511) | Write the Calculator and the tool calculate | M |
| 484 | [E24-13](https://github.com/artyomsv/scrivener/issues/518) | Write AnswerChecker with the rules for citations | M |
| 485 | [E25-01](https://github.com/artyomsv/scrivener/issues/532) | Create the module pack-ch-zh-tax and its year support | S |
| 486 | [E24-18](https://github.com/artyomsv/scrivener/issues/523) | Build the job packet of a run with exactly the approved documents | M |
| 487 | [E25-11](https://github.com/artyomsv/scrivener/issues/542) | Build YearFactsBuilder | M |
| 488 | [E25-02](https://github.com/artyomsv/scrivener/issues/533) | Define the document types and fields of the pack | M |
| 489 | [E24-14](https://github.com/artyomsv/scrivener/issues/519) | Check amounts and calculate them again | S |
| 490 | [E24-15](https://github.com/artyomsv/scrivener/issues/520) | Find figures, links and law articles that have no source | S |
| 491 | [E24-19](https://github.com/artyomsv/scrivener/issues/524) | Take in the result of a run | M |
| 492 | [E25-08](https://github.com/artyomsv/scrivener/issues/539) | Add the tables period, filing and frozen_filing, and PeriodDao | M |
| 493 | [E25-12](https://github.com/artyomsv/scrivener/issues/543) | Keep calculated values up to date | M |
| 494 | [E25-14](https://github.com/artyomsv/scrivener/issues/545) | Build ChecklistEngine in the core | S |
| 495 | [E25-15](https://github.com/artyomsv/scrivener/issues/546) | Write the checklist of the pack without an earlier year | M |
| 496 | [E24-20](https://github.com/artyomsv/scrivener/issues/525) | Return the list of runs and the answer of a run | M |
| 497 | [E25-09](https://github.com/artyomsv/scrivener/issues/540) | List and add years, and add a year when a person confirms it | M |
| 498 | [E25-13](https://github.com/artyomsv/scrivener/issues/544) | Check the sum of the salary certificate in the pack | S |
| 499 | [E25-16](https://github.com/artyomsv/scrivener/issues/547) | Add the items of the checklist that look at the year before | S |
| 500 | [E25-18](https://github.com/artyomsv/scrivener/issues/549) | Calculate the overview of a year in the pack | S |
| 501 | [E24-21](https://github.com/artyomsv/scrivener/issues/526) | Delete a run | S |
| 502 | [E25-03](https://github.com/artyomsv/scrivener/issues/534) | Add the texts of the pack to the web app | S |
| 503 | [E24-22](https://github.com/artyomsv/scrivener/issues/527) | Build page P16: ask a question and see all runs | M |
| 504 | [E25-19](https://github.com/artyomsv/scrivener/issues/550) | Find missing papers and large changes in the pack | S |
| 505 | [E25-17](https://github.com/artyomsv/scrivener/issues/548) | Serve the checklist and store the mark "not needed" | S |
| 506 | [E23-11](https://github.com/artyomsv/scrivener/issues/496) | Check signatures before a release is used | S |
| 507 | [E25-20](https://github.com/artyomsv/scrivener/issues/551) | Serve the overview and check the answers of the pack | S |
| 508 | [E25-22](https://github.com/artyomsv/scrivener/issues/553) | Build page P11: checklist of a year | S |
| 509 | [E25-23](https://github.com/artyomsv/scrivener/issues/554) | Build page P10: overview of a year | M |
| 510 | [E24-23](https://github.com/artyomsv/scrivener/issues/528) | Build the approval dialog D-RUN-APPROVAL | M |
| 511 | [E23-15](https://github.com/artyomsv/scrivener/issues/500) | Build page P19 with the list of sources | S |
| 512 | [E23-16](https://github.com/artyomsv/scrivener/issues/501) | Build page P20 for one source | S |
| 513 | [E24-24](https://github.com/artyomsv/scrivener/issues/529) | Build page P17: progress, stop and end states | S |
| 514 | [E24-25](https://github.com/artyomsv/scrivener/issues/530) | Show the answer on P17 with citations and amounts | M |
| 515 | [E25-10](https://github.com/artyomsv/scrivener/issues/541) | Delete a year with its documents | M |
| 516 | [E24-07](https://github.com/artyomsv/scrivener/issues/512) | Clean and fence the text of papers | S |
| 517 | [E23-17](https://github.com/artyomsv/scrivener/issues/502) | Build page P28 for the corpus editor | S |
| 518 | [E24-08](https://github.com/artyomsv/scrivener/issues/513) | Write the tools list_documents and read_document | S |
| 519 | [E23-10](https://github.com/artyomsv/scrivener/issues/495) | Withdraw a source version | S |
| 520 | [E23-12](https://github.com/artyomsv/scrivener/issues/497) | Compare a new version with the approved one | S |
| 521 | [E23-18](https://github.com/artyomsv/scrivener/issues/503) | Add and upload a version on P29 | S |
| 522 | [E24-09](https://github.com/artyomsv/scrivener/issues/514) | Add the core prompt of the agent, version 1 | S |
| 523 | [E23-19](https://github.com/artyomsv/scrivener/issues/504) | Compare, approve and withdraw on P29 | M |
| 524 | [E24-10](https://github.com/artyomsv/scrivener/issues/515) | Write the agent loop with its limits and finish | M |
| 525 | [E26-05](https://github.com/artyomsv/scrivener/issues/559) | Store open questions with a history that only grows | S |
| 526 | [E26-06](https://github.com/artyomsv/scrivener/issues/561) | Add the paths for open questions | S |
| 527 | [E23-20](https://github.com/artyomsv/scrivener/issues/505) | Import and approve the first official sources | M |
| 528 | [E24-12](https://github.com/artyomsv/scrivener/issues/517) | Turn the answer of the model into agent-result | S |
| 529 | [E26-14](https://github.com/artyomsv/scrivener/issues/569) | Build page P18: open questions | M |
| 530 | [E25-04](https://github.com/artyomsv/scrivener/issues/535) | Write the split and reading instructions of the pack | M |
| 531 | [E26-01](https://github.com/artyomsv/scrivener/issues/556) | Write the tool propose in the sandbox | S |
| 532 | [E24-26](https://github.com/artyomsv/scrivener/issues/531) | Prove the walls with a fake model that obeys bad text | M |
| 533 | [E25-06](https://github.com/artyomsv/scrivener/issues/537) | List the official sources that the pack needs | S |
| 534 | [E26-02](https://github.com/artyomsv/scrivener/issues/557) | Check and store the proposals at the intake | M |
| 535 | [E26-08](https://github.com/artyomsv/scrivener/issues/563) | Choose the documents of a year analysis | M |
| 536 | [E26-03](https://github.com/artyomsv/scrivener/issues/558) | Decide on proposals for values and documents | M |
| 537 | [E24-11](https://github.com/artyomsv/scrivener/issues/516) | Add the context guard of the loop | S |
| 538 | [E26-09](https://github.com/artyomsv/scrivener/issues/564) | Start a year analysis with findings and values | M |
| 539 | [E26-16](https://github.com/artyomsv/scrivener/issues/571) | Compare key values over several years (priority S) | M |
| 540 | [E25-21](https://github.com/artyomsv/scrivener/issues/552) | Build page P09: list of years | S |
| 541 | [E26-04](https://github.com/artyomsv/scrivener/issues/560) | Accept proposals for the checklist and for open questions | S |
| 542 | [E25-24](https://github.com/artyomsv/scrivener/issues/555) | Show the current year and the next step on the home page | S |
| 543 | [E26-07](https://github.com/artyomsv/scrivener/issues/562) | Add answers and open questions to the export | S |
| 544 | [E26-10](https://github.com/artyomsv/scrivener/issues/565) | Return the findings with a year analysis, also after a failure | S |
| 545 | [E25-05](https://github.com/artyomsv/scrivener/issues/536) | Measure the reading instructions with official samples | M |
| 546 | [E26-11](https://github.com/artyomsv/scrivener/issues/566) | Add "Analyse a year" to P16 and to the approval dialog | M |
| 547 | [E26-13](https://github.com/artyomsv/scrivener/issues/568) | Show proposals on P17 with accept and reject | M |
| 548 | [E26-17](https://github.com/artyomsv/scrivener/issues/572) | Build page P15: compare years (priority S) | M |
| 549 | [E25-07](https://github.com/artyomsv/scrivener/issues/538) | Write the analyst instructions of the pack | S |
| 550 | [E26-12](https://github.com/artyomsv/scrivener/issues/567) | Show the findings of the app first on P17 | S |
| 551 | [E26-15](https://github.com/artyomsv/scrivener/issues/570) | Show open questions on the home page and in the year | S |

</details>

### G8

You finish one tax return. Priority 3.

<details><summary>91 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 552 | [E27-03](https://github.com/artyomsv/scrivener/issues/575) | Build the rule set frame and the test for tax constants | S |
| 553 | [E27-07](https://github.com/artyomsv/scrivener/issues/579) | List all sections and lines of the 2026 form in the pack | M |
| 554 | [E27-02](https://github.com/artyomsv/scrivener/issues/574) | Define in the pack interface which own entries a pack knows | S |
| 555 | [E27-05](https://github.com/artyomsv/scrivener/issues/577) | Store the return: FilingDao and its locked content | S |
| 556 | [E27-08](https://github.com/artyomsv/scrivener/issues/580) | Calculate the state of each guide line and use own entries | M |
| 557 | [E27-06](https://github.com/artyomsv/scrivener/issues/578) | Create, read and change the return through the API | M |
| 558 | [E27-09](https://github.com/artyomsv/scrivener/issues/581) | Serve the guide and check the answer of the pack in the core | M |
| 559 | [E28-01](https://github.com/artyomsv/scrivener/issues/602) | Open the fill guide page P12 with its start states | S |
| 560 | [E30-05](https://github.com/artyomsv/scrivener/issues/639) | Write runbooks R06 and R09 | S |
| 561 | [E30-06](https://github.com/artyomsv/scrivener/issues/640) | Write runbooks R07 and R08 | S |
| 562 | [E30-25](https://github.com/artyomsv/scrivener/issues/658) | Choose the product name (D13) | S |
| 563 | [E28-03](https://github.com/artyomsv/scrivener/issues/604) | Show sections and lines of the guide in the pack page | M |
| 564 | [E29-01](https://github.com/artyomsv/scrivener/issues/618) | Define how the server gets German labels and rows for printable lists | S |
| 565 | [E30-26](https://github.com/artyomsv/scrivener/issues/669) | Set up the owner system | M |
| 566 | [E29-02](https://github.com/artyomsv/scrivener/issues/619) | List the papers that the canton asks for | S |
| 567 | [E29-06](https://github.com/artyomsv/scrivener/issues/623) | Store the frozen return: DAO and locked content | S |
| 568 | [E28-04](https://github.com/artyomsv/scrivener/issues/605) | Show the calculation, values and sources of one line | M |
| 569 | [E29-07](https://github.com/artyomsv/scrivener/issues/624) | Build the content of a frozen return | M |
| 570 | [E30-02](https://github.com/artyomsv/scrivener/issues/637) | Raise each kind of security alarm once and count it | M |
| 571 | [E27-24](https://github.com/artyomsv/scrivener/issues/596) | Calculate the state DRAFT or READY of the return | S |
| 572 | [E30-01](https://github.com/artyomsv/scrivener/issues/636) | Complete the metrics and compare them with the specification | S |
| 573 | [E30-04](https://github.com/artyomsv/scrivener/issues/638) | Write runbooks R01, R04 and R05 | S |
| 574 | [E27-04](https://github.com/artyomsv/scrivener/issues/576) | Enter the 2026 tax constants with their sources | M |
| 575 | [E29-08](https://github.com/artyomsv/scrivener/issues/625) | Freeze a return with filing date and receipt | M |
| 576 | [E28-07](https://github.com/artyomsv/scrivener/issues/608) | Let the user add an own entry to a line | S |
| 577 | [E30-03](https://github.com/artyomsv/scrivener/issues/641) | Write the alarm rules with a rule test | S |
| 578 | [E28-08](https://github.com/artyomsv/scrivener/issues/609) | Ask the questions that no paper answers | M |
| 579 | [E29-10](https://github.com/artyomsv/scrivener/issues/627) | Read a frozen return and compare it with the filed one | M |
| 580 | [E27-13](https://github.com/artyomsv/scrivener/issues/585) | Calculate travel, meals and shift work (C07 to C09) | M |
| 581 | [E27-12](https://github.com/artyomsv/scrivener/issues/584) | Calculate securities, assets and debts (C04, C05, C33 to C35) | M |
| 582 | [E27-15](https://github.com/artyomsv/scrivener/issues/587) | Calculate pillar 3a and pension fund purchases (C14, C15, C19) | M |
| 583 | [E28-09](https://github.com/artyomsv/scrivener/issues/610) | Show totals only after the user says that a part is complete | S |
| 584 | [E27-18](https://github.com/artyomsv/scrivener/issues/590) | Calculate childcare, child and couple amounts (C23, C30, C31) | M |
| 585 | [E28-02](https://github.com/artyomsv/scrivener/issues/603) | Show a guide without a page of the pack in the core | S |
| 586 | [E27-17](https://github.com/artyomsv/scrivener/issues/589) | Calculate education costs (C20) | S |
| 587 | [E28-06](https://github.com/artyomsv/scrivener/issues/607) | Add the Copy button for a ready amount | S |
| 588 | [E29-09](https://github.com/artyomsv/scrivener/issues/626) | Notice a change after the return was frozen | S |
| 589 | [E27-14](https://github.com/artyomsv/scrivener/issues/586) | Calculate flat job costs, side job costs and their sum (C10 to C12) | S |
| 590 | [E28-05](https://github.com/artyomsv/scrivener/issues/606) | Show state tax and federal tax side by side | S |
| 591 | [E29-03](https://github.com/artyomsv/scrivener/issues/620) | Serve the attachment list through the API | S |
| 592 | [E29-13](https://github.com/artyomsv/scrivener/issues/630) | Add the freeze panel to the fill guide | M |
| 593 | [E29-15](https://github.com/artyomsv/scrivener/issues/632) | Show the frozen return page P14 | M |
| 594 | [E28-12](https://github.com/artyomsv/scrivener/issues/613) | Make the fill guide work with the keyboard and on a phone | M |
| 595 | [E27-20](https://github.com/artyomsv/scrivener/issues/592) | Calculate debt interest and the two-earner deduction (C13, C24) | M |
| 596 | [E28-10](https://github.com/artyomsv/scrivener/issues/611) | Give the bank tax statement the state "import in form" | S |
| 597 | [E29-04](https://github.com/artyomsv/scrivener/issues/621) | Show the attachments page P13 with downloads | S |
| 598 | [E29-11](https://github.com/artyomsv/scrivener/issues/628) | Delete a frozen return | S |
| 599 | [E29-12](https://github.com/artyomsv/scrivener/issues/629) | Ask again before a document of a frozen return is deleted | M |
| 600 | [E27-11](https://github.com/artyomsv/scrivener/issues/583) | Calculate the income lines from salary and allowances (C01 to C03) | S |
| 601 | [E27-16](https://github.com/artyomsv/scrivener/issues/588) | Calculate the insurance premiums of form 365 (C16 to C18) | S |
| 602 | [E27-19](https://github.com/artyomsv/scrivener/issues/591) | Calculate asset costs and party donations (C21, C22) | S |
| 603 | [E28-11](https://github.com/artyomsv/scrivener/issues/612) | Offer the unchanged bank file for the import in ZHprivateTax | S |
| 604 | [E28-13](https://github.com/artyomsv/scrivener/issues/614) | Return to the same line after a lock | S |
| 605 | [E29-05](https://github.com/artyomsv/scrivener/issues/622) | Print the lists that the form asks for | S |
| 606 | [E29-14](https://github.com/artyomsv/scrivener/issues/631) | Show "changed after filing" and allow a second freeze | S |
| 607 | [E29-16](https://github.com/artyomsv/scrivener/issues/633) | Show differences and delete a copy on P14 | S |
| 608 | [E29-18](https://github.com/artyomsv/scrivener/issues/635) | Test attachments and freeze in the browser and turn the pages on | S |
| 609 | [E28-14](https://github.com/artyomsv/scrivener/issues/615) | Test the fill guide path in the browser | S |
| 610 | [E27-22](https://github.com/artyomsv/scrivener/issues/594) | Calculate total income, total deductions and net income (C06, C25, C26) | S |
| 611 | [E27-25](https://github.com/artyomsv/scrivener/issues/597) | Map each guide line to the names of eCH-0278 and eCH-0119 | S |
| 612 | [E27-23](https://github.com/artyomsv/scrivener/issues/595) | Calculate health costs, donations and taxable income (C27 to C29, C32) | M |
| 613 | [E30-14](https://github.com/artyomsv/scrivener/issues/649) | Write the generator for a full TEST- vault | M |
| 614 | [E30-11](https://github.com/artyomsv/scrivener/issues/646) | Run axe on every page, dialog, state and theme | M |
| 615 | [E30-09](https://github.com/artyomsv/scrivener/issues/644) | Take a full stolen copy and search it for readable content | M |
| 616 | [E27-27](https://github.com/artyomsv/scrivener/issues/599) | Compare the 2026 constants with the full-year documents of the canton | M |
| 617 | [E28-15](https://github.com/artyomsv/scrivener/issues/616) | Compare the fill guide with ZHprivateTax by hand | M |
| 618 | [E30-10](https://github.com/artyomsv/scrivener/issues/645) | Try to open the stolen copy with every server secret | M |
| 619 | [E30-12](https://github.com/artyomsv/scrivener/issues/647) | Test the long keyboard flows and all pages on small screens | M |
| 620 | [E30-24](https://github.com/artyomsv/scrivener/issues/657) | Complete the main path test T-UIX-01 | M |
| 621 | [E27-29](https://github.com/artyomsv/scrivener/issues/601) | Review the calculation rules C01 to C35 | M |
| 622 | [E30-07](https://github.com/artyomsv/scrivener/issues/642) | Run the canary search over the full flow with all faults | M |
| 623 | [E30-15](https://github.com/artyomsv/scrivener/issues/650) | Measure unlock, search and memory with a full vault | M |
| 624 | [E27-28](https://github.com/artyomsv/scrivener/issues/600) | Set the 2026 constants to CONFIRMED and correct the differences | S |
| 625 | [E30-17](https://github.com/artyomsv/scrivener/issues/652) | Write the AI quality program with its metrics | M |
| 626 | [E30-19](https://github.com/artyomsv/scrivener/issues/654) | Kill the service at random times during a key change (T-KEY-02) | S |
| 627 | [E30-27](https://github.com/artyomsv/scrivener/issues/670) | Repeat the device test with the final host names | S |
| 628 | [E30-20](https://github.com/artyomsv/scrivener/issues/655) | Add the long tests as areas of the full run | M |
| 629 | [E30-28](https://github.com/artyomsv/scrivener/issues/671) | Test the pages with a screen reader | M |
| 630 | [E30-29](https://github.com/artyomsv/scrivener/issues/672) | Finish one real tax year on the owner system | M |
| 631 | [E30-18](https://github.com/artyomsv/scrivener/issues/653) | Add ai-quality.yml with the approval of the owner | S |
| 632 | [E30-08](https://github.com/artyomsv/scrivener/issues/643) | Check that no browser place keeps content after a lock | M |
| 633 | [E27-01](https://github.com/artyomsv/scrivener/issues/573) | Confirm the tax cases of the MVP (D7) and the fill guide (D5) | S |
| 634 | [E27-10](https://github.com/artyomsv/scrivener/issues/582) | Accept proposals for own entries of the return | S |
| 635 | [E27-21](https://github.com/artyomsv/scrivener/issues/593) | Find possible deductions and missing childcare papers in the pack | S |
| 636 | [E27-26](https://github.com/artyomsv/scrivener/issues/598) | Test the calculations with examples from official documents | S |
| 637 | [E28-16](https://github.com/artyomsv/scrivener/issues/617) | Correct names, order and number format after the comparison | S |
| 638 | [E29-17](https://github.com/artyomsv/scrivener/issues/634) | Add returns and frozen copies to the export | S |
| 639 | [E30-13](https://github.com/artyomsv/scrivener/issues/648) | Compare screenshots of all pages for a review by a person | S |
| 640 | [E30-16](https://github.com/artyomsv/scrivener/issues/651) | Measure a key change of a full vault | S |
| 641 | [E30-21](https://github.com/artyomsv/scrivener/issues/656) | Forbid false promises in all texts | S |
| 642 | [E30-30](https://github.com/artyomsv/scrivener/issues/673) | Write the MVP acceptance record with nine proofs | S |

</details>

### G9

Other households may join. Priority 4.

<details><summary>30 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 643 | [E31-01](https://github.com/artyomsv/scrivener/issues/674) | Start a full new encryption after a lost or stolen key | M |
| 644 | [E31-06](https://github.com/artyomsv/scrivener/issues/679) | Install an admission policy for all pods of the sandbox namespace | M |
| 645 | [E31-02](https://github.com/artyomsv/scrivener/issues/675) | Encrypt all database records again with new data keys | M |
| 646 | [E31-08](https://github.com/artyomsv/scrivener/issues/681) | Send the pod token once with the key request | S |
| 647 | [E31-10](https://github.com/artyomsv/scrivener/issues/683) | Choose the Swiss host and prove gVisor on a test node | M |
| 648 | [E31-09](https://github.com/artyomsv/scrivener/issues/682) | Check the pod token before the job packet is given | M |
| 649 | [E31-03](https://github.com/artyomsv/scrivener/issues/676) | Write all stored objects again under new names and keys | M |
| 650 | [E31-07](https://github.com/artyomsv/scrivener/issues/680) | Limit the network rules of the runner and check the policy at start | S |
| 651 | [E31-13](https://github.com/artyomsv/scrivener/issues/685) | Sign every image digest in the release | M |
| 652 | [E31-11](https://github.com/artyomsv/scrivener/issues/684) | Install production on the Swiss host with gVisor | M |
| 653 | [E31-14](https://github.com/artyomsv/scrivener/issues/686) | Refuse unsigned images in the cluster | M |
| 654 | [E31-18](https://github.com/artyomsv/scrivener/issues/690) | Move the backup to a Swiss place with object lock | M |
| 655 | [E31-16](https://github.com/artyomsv/scrivener/issues/688) | Choose the alarm channel | S |
| 656 | [E31-20](https://github.com/artyomsv/scrivener/issues/692) | Prepare the package for the external crypto review | M |
| 657 | [E31-17](https://github.com/artyomsv/scrivener/issues/689) | Send alarms to the chosen channel and test each kind | S |
| 658 | [E31-24](https://github.com/artyomsv/scrivener/issues/696) | Get the answers of a lawyer | M |
| 659 | [E31-23](https://github.com/artyomsv/scrivener/issues/695) | Do the data protection impact assessment | M |
| 660 | [E36-14](https://github.com/artyomsv/scrivener/issues/701) | Make the release ready for a private repository | M |
| 661 | [E31-04](https://github.com/artyomsv/scrivener/issues/677) | Test the full new encryption with breaks at each call | M |
| 662 | [E31-15](https://github.com/artyomsv/scrivener/issues/687) | Copy the access log each day to write-once storage | M |
| 663 | [E31-19](https://github.com/artyomsv/scrivener/issues/691) | Remove permanent admin access to production | M |
| 664 | [E31-21](https://github.com/artyomsv/scrivener/issues/693) | Order the external crypto review and decide about its findings | M |
| 665 | [E31-22](https://github.com/artyomsv/scrivener/issues/694) | Order an external security test of the whole app | M |
| 666 | [E31-28](https://github.com/artyomsv/scrivener/issues/700) | Do the restore test and the incident exercise on production | M |
| 667 | [E31-05](https://github.com/artyomsv/scrivener/issues/678) | Add "Lost or stolen" to the keys page | S |
| 668 | [E31-25](https://github.com/artyomsv/scrivener/issues/697) | Publish the checked privacy, consent and terms texts | S |
| 669 | [E31-26](https://github.com/artyomsv/scrivener/issues/698) | Sign the contracts with the host and the AI provider | S |
| 670 | [E31-27](https://github.com/artyomsv/scrivener/issues/699) | Test the value review with a screen reader | S |
| 671 | [E31-29](https://github.com/artyomsv/scrivener/issues/702) | Make the repository private before the first external user | S |
| 672 | [E31-30](https://github.com/artyomsv/scrivener/issues/703) | Pass the gate list and invite the first household | S |

</details>

### G10

Later ideas. Priority 4.

<details><summary>19 tasks</summary>

| No. | Task | What | Size |
|---|---|---|---|
| 673 | [E32-01](https://github.com/artyomsv/scrivener/issues/704) | Decide which later topics are built, and in which order | S |
| 674 | [E32-02](https://github.com/artyomsv/scrivener/issues/706) | Design partner access and change the shared contracts first | M |
| 675 | [E32-08](https://github.com/artyomsv/scrivener/issues/712) | Ask the tax office about eCH-0119, eCH-0278 and access | S |
| 676 | [E32-03](https://github.com/artyomsv/scrivener/issues/707) | Add vault members to the database and to may_access | S |
| 677 | [E32-04](https://github.com/artyomsv/scrivener/issues/708) | Invite a partner and seal the vault key to the partner methods | M |
| 678 | [E32-16](https://github.com/artyomsv/scrivener/issues/720) | Choose the next canton and check the pack interface for it | S |
| 679 | [E32-09](https://github.com/artyomsv/scrivener/issues/713) | Check the mapping of guide lines to eCH by meaning | M |
| 680 | [E32-17](https://github.com/artyomsv/scrivener/issues/721) | Create the pack module of the next canton without rules | M |
| 681 | [E32-12](https://github.com/artyomsv/scrivener/issues/716) | Get the permission for electronic filing | S |
| 682 | [E32-05](https://github.com/artyomsv/scrivener/issues/709) | Remove a partner with a new vault key | M |
| 683 | [E32-10](https://github.com/artyomsv/scrivener/issues/714) | Write the return as eCH-0119 XML and check it against the schema | M |
| 684 | [E32-13](https://github.com/artyomsv/scrivener/issues/717) | Design the electronic filing with its own network way | M |
| 685 | [E32-18](https://github.com/artyomsv/scrivener/issues/722) | Add the official sources of the next canton to the corpus | M |
| 686 | [E32-06](https://github.com/artyomsv/scrivener/issues/710) | Add the partner block to the settings page P22 | S |
| 687 | [E32-14](https://github.com/artyomsv/scrivener/issues/718) | Send a frozen return to the test system of the tax office | M |
| 688 | [E32-07](https://github.com/artyomsv/scrivener/issues/711) | Test a shared vault with two members and a stranger | M |
| 689 | [E32-19](https://github.com/artyomsv/scrivener/issues/723) | Plan and build the first section of rules for the next canton | M |
| 690 | [E32-11](https://github.com/artyomsv/scrivener/issues/715) | Add the eCH-0119 export to the frozen return page P14 | S |
| 691 | [E32-15](https://github.com/artyomsv/scrivener/issues/719) | Build the final summary and the confirmation of the filing | S |

</details>
