# Rules for people and build agents

Max 150 lines. The specification decides: [docs/spec/README.md](docs/spec/README.md) holds the shared names, and each part owns its topic. If this page and the specification differ, the specification is right; correct this page.

## Before you start

1. Take the next free task of the lowest open goal in [docs/roadmap.md](docs/roadmap.md).
2. Read the issue and each section of the specification that it names.
3. If the specification is wrong, or a version does not exist, say so and propose the smallest correction. Do not work around it in silence.

## How we work

- **CI verifies, not the local computer.** No build, test or linter runs on a developer machine that people and agents share. Push the branch and read the log on GitHub. Small scripts that need no build may run locally.
- **Only what you saw green in a CI log is tested.** Everything else is "not verified". Say it like this in the pull request.
- **An issue is closed only when its work is merged and tested.** A person or the coordinator closes it by hand. Never by a keyword: no "close", "fix" or "resolve" before an issue number, in no commit and no pull request.
- Name an issue in the full form: `Part of artyomsv/scrivener#N`.
- One small pull request per task or group of tasks. Never push to `master` when pull requests are required. Never merge your own work without the check of a second reader.
- Commit: imperative subject, max 72 characters. The body says why. It names no tool, model or company as author.
- **Each change of a product file adds one new file to `changelog.d/`:** `node tools/changelog/changelog.mjs new <type> <slug> <text>`. Changes of only documents, `ci/`, `tools/` or tests need none. Rules: [changelog.d/README.md](changelog.d/README.md).
  - A user or operator can notice it: `added`, `changed`, `deprecated`, `removed`, `fixed` or `security`. Nobody can: `internal`. Nothing to say: `none`, with the reason.
  - An operator must do something: set `upgrade` and say it in the body.
- Unfinished work is behind a feature flag. `master` always works. A flag is one entry in `docvault.service.ops.Features` with its day and reason, off by default, and gone before it is 90 days old (T-ARC-20). It hides a function and never replaces a security check.
- Copy code only from code-spire and adapt it (TD7). Check the author history of the file first, and add one line to `NOTICE`: source path and commit.

## UI work

- Read [design/brand/BRAND.md](design/brand/BRAND.md) first. Colours, type, space and motion come only from [design/brand/tokens.css](design/brand/tokens.css).
- **Compare each page, state and dialog with [design/reference](design/reference/README.md):** open the HTML file for sizes, order and names, and the JPG for the look. Desktop light always; for the normal state also desktop dark and phone light.
- Repair each difference, or name it in the pull request with a reason (part 10, section 14.3).
- The reference decides about layout and look. Part 08 decides about content, texts and states. Do not copy the code of the mock-up.
- Every text exists in German and English.

## Module rules

The full list is in [README, section 3](docs/spec/README.md#3-modules-and-packages). Modules are flat folders at the top level. A module appears when a step needs it.

1. No module depends on `vault-service` or `sandbox-runner`.
2. `sandbox-*` and `gateway` never depend on `vault-crypto`. They cannot open anything.
3. The core does not know the pack. No text "tax", "zurich", "steuer" or "ech-0" in its code, tables or paths.
4. Tink and `javax.crypto` only in `vault-crypto`. Exception: TLS classes.
5. SQL and `java.sql` only in packages named `dao` and in `docvault.service.db`. A feature never uses the `dao` of another feature.
6. `vault-service` and `agent` log only through their `SafeLog`: codes, IDs, numbers and times. Only during the start may a library write its full message (part 09, section 16.3).
7. A new name at the top level of the repository needs an entry in the list of `arch`.

## Name rules

The full list is in [README, section 5](docs/spec/README.md#5-naming-rules).

- The code name is `docvault`. The product name can change, so it is only in `app.name` and `docvault.brand.name`.
- A name, state, path, code or limit changes in the specification first, in the same pull request. A used code is never used again for something else.
- Java: 4 spaces, explicit types and no `var`, records for data. A record with content has the line `// holds content` before it and its own `toString()`. Everything else: 2 spaces. TypeScript: `interface` for object shapes.
- Tables and columns: singular, snake case. States: `UPPER_SNAKE`. Codes: `lower_snake`. REST paths: plural, kebab case, only opaque IDs. JSON: camelCase.
- Migrations: `V<number>__<feature>_<what>.sql`. They may be rewritten until the first real document is stored. This has not happened yet.
- **First add, then use, then remove, each in its own release.** After a file that breaks the version before (`DROP`, `RENAME`, a changed type, `SET NOT NULL`, a new rule for old rows) the only way back is a restore. Such a file replaces `ops.oldest_app_schema()` with its own number, and the fragment says "restore". `ci/migration-check.sh` names each such file.
- A class has max 300 lines, a method max 40. Comments say why, in simple English.

## Private data

This repository is public.

- No real name, address, email, device, host, local path, password or key in any file, commit, issue or log.
- No real document. Real papers never go into Git or CI.
- Test data is plainly made up: names start with `TEST-`, leak markers with `CANARY-`, amounts CHF 0.00 or 0.01, dates 1970-01-01.
- Documents and pictures with tax content only under `testdata/`.
- A readable user file never reaches a disk, a log, an artifact or a backup.

## Checks and pipeline

- Once per clone: `git config core.hooksPath ci/hooks`. The hook runs the secret scan and the file guard on the staged files, and checks staged changelog fragments.
- Each check is a script in `ci/` with an exit code. A workflow only calls it.
- **Each guard has a self-test with a planted fault.** A search that finds nothing must first find a planted marker. The self-test is a step of one job `self-tests-...`, and each file that it reads has a row in `ci/changes.paths`; `ci/self-tests.mjs` checks both.
- A new top-level folder or a new job needs a row in `ci/changes.paths`. A path without a row switches on every job.
- Workflows: `contents: read`, foreign actions pinned to a full commit ID with the version in a comment, a time limit per job, no secret in a pull request, no `pull_request_target`.
- Versions are fixed numbers in their one home: `gradle/libs.versions.toml`, `ui/package.json`, `e2e/package.json`, `docproc/requirements.txt`, `docproc/dev/requirements.txt`, `tools/test-files/requirements.txt`, `deploy/images.lock`, `ci/tools.lock`. Each download is checked with SHA-256.
- After a change of a Java library or plugin, the hashes (`gradle/verification-metadata.xml`) and all `*gradle.lockfile` are written again by one command: `ci/dependency-files.sh write`. CI runs it: push the change, take the artifact with `gh run download <run> -n dependency-files`, look at each changed line, commit. Never write a hash by hand.
- Dependabot changes only versions, and nothing merges by itself. For Java, a person or build agent adds the hashes and lock files of the line above to the branch of the bot. For a new Gradle, the hash in `ci/wrapper-check.sh` comes from the published page. A new folder with versions needs a line in `.github/dependabot.yml` (T-ARC-18).
- A red full run (`nightly.yml`) has an owner on the same day. It blocks the release of this commit, not merges. The issue "Full run is red" names the areas; a person closes it after "green again".
- `ci/image-updates.sh` prints newer foreign images. A person changes the row in `deploy/images.lock`.
- Our commit IDs have 64 characters (SHA-256). A tool with JGit cannot read this repository.
- There is no mode without login, without TLS or without row-level security, also not in a test.

## Unstable browser tests

Part 11, section 7.7. A test that is sometimes red is a fault.

- One issue per unstable test. It is repaired or removed within 7 days.
- Until then an entry in `e2e/quarantine.yaml` can take it out, max 7 days: with issue, reason and end date. No `skip`, no `fixme`, no `retries`.
- Tests of isolation, keys, lock and consent have the tag `@no-repeat` and own files. They are never in quarantine and never repeat: an unstable one can be a real race.
- A new or changed browser test runs 10 times in its pull request, and each run must be green.
- "Run again" on GitHub is a repeat too. Read the log first.

## Definition of done

One pull request (part 10, section 20):

1. The issue names the requirement ID and one check. The check is a test and is in the trace.
2. A test fails without the change.
3. All `gate` checks are green on the last commit.
4. A new table, column, route, code, state, limit or log field is in the specification, in the same pull request.
5. A new route has an isolation case. A new table has row-level security. A new locked record is opened by T-CPY-03.
6. New text exists in German and English. A new page passes axe, keyboard and 320 px, and was compared with the reference design.
7. No new readable field without a security review (NFR-05).
8. Unfinished work is behind a flag with an end date.
9. A claim without proof is in [docs/UNVERIFIED.md](docs/UNVERIFIED.md).
10. Crypto, DAO, session, gateway and CI changes are read by a second pair of eyes, and the owner approves.
11. A change of a product file has a changelog fragment of the right type.
12. A change that stores a new kind of data, or makes a planned right work, changes its row on the privacy page (`ui/src/app/privacy/content.ts`).

One build step: its part of the main path runs in the set `@pr`, and without it the step is not done ([e2e/README.md](e2e/README.md)); all its requirements have passing tests, the nightly run is green three nights in a row, the runbooks are changed, and the owner has used the function on the local stack.
