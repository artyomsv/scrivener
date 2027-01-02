# Specification 11: CI, end-to-end tests, changelog, images and release

Status: design phase, 23.12.2026. No workflow exists. The shared contracts are in [README.md](README.md). (T) marks a target or an estimate that nobody measured here. "Not verified" marks a fact that nobody tested. "Measured" means: read from the GitHub run data of the public model project [code-spire](https://github.com/artyomsv/code-spire) on 23.12.2026. This repository has no workflow run yet.

This part owns the workflows, required checks and branch rules, how end-to-end tests run, changelog fragments, the way of an image from commit to digest, the release, `release.json`, and our side of the interface to the deployment. Not here: scan rules, image content, Dockerfile rules, compose, chart, backup and restore ([09](09-build-deploy-operate.md)); the test cases, test data rules and architecture tests ([10](10-testing-and-quality.md)).

Where this part and part 09, sections 5, 7.2, 22 and 23, say different things, this part is the newer proposal. Part 09 gets its correction in slice CD02.

Contents: 1 Principles. 2 Pipeline map. 3 Common rules of all workflows. 4 Workflows one by one. 5 Required checks and branch rules. 6 Day-one set, and what each build step adds. 7 End-to-end tests. 8 Changelog fragments. 9 Images. 10 Release. 11 Hand-over to the deployment. 12 When the repository becomes private. 13 SHA-256 rules. 14 Numbers that the pipeline keeps about itself. 15 Open decisions. 16 Not verified. 17 Build slices.

---

## 1. Principles

1. **Build once, promote by digest.** A commit on `master` is built one time. Tests, scan, release and every stage use exactly these bytes. A release builds nothing.
2. **The proof belongs to a commit, not to a date.** "The night was green" proves nothing about a later commit.
3. **A check that does not block is not a gate.** Each check has a place where it stops something: merge, candidate or release.
4. **A red run has an owner on the same day.** In the model project a nightly run stayed red 116 times in a row (measured), because nothing depended on it.
5. **The queue is a cost.** Few large jobs are faster than many small ones, because all jobs of an account share one limit.
6. **Compile once.** One Gradle run and one npm run make the outputs. Image builds only copy them.
7. **Pull, never push, to production.** This repository has no credential, address or trigger of a running system.
8. **The main path runs in a browser on each pull request**, from the first page on.
9. **Each check is a script in `ci/` with an exit code** (09, section 1). A workflow only calls it.
10. **Every guard has a self-test with a planted fault** (10, section 1).

What the model project taught us, in numbers:

| Measured | Value | Effect on this design |
|---|---|---|
| Release with emulated arm64 / with native runners | median about 43 to 45 min / 6.7 min | No emulation. `amd64` only |
| Release that builds each image a second time | 34.7 runner minutes in 22 jobs (one release) | Promote by digest |
| Sign and tag ten images one after the other | 79 to 110 s | Sign one file |
| Failed image runs caused by download limits of Maven Central inside parallel Docker builds | 9 of 10 | No Gradle in a Dockerfile |
| Write the image layer cache to GitHub, per Java image | 23 to 103 s, saves about 35 to 45 s | No layer cache for the light images |
| Image that only copies finished Gradle output | 8 to 17 s | Thin Dockerfiles |
| Restore the scanner database from the GitHub cache / load it new | 11 to 32 s / 21 to 29 s. In all 8 jobs that we read, the cached one was too old and was loaded again | No cache for the scanner database |
| A gate job that only waits for a free machine, worst case | 33 min | Few jobs in a row, not only few at the same time |
| Pull request checks, normal / while many bot pull requests wait | median about 10 min / 43 to 52 min | Max 10 jobs in a normal pull request (section 4); bots limited |

---

## 2. Pipeline map

```mermaid
flowchart TD
    W["Work branch, local hook"] --> PR["Pull request"]
    PR --> CI["ci gate"]
    PR --> SEC["security gate"]
    PR --> IMG["images gate: build, stack, browser"]
    PR --> CLU["cluster gate"]
    CI --> M["Merge to master"]
    SEC --> M
    IMG --> M
    CLU --> M
    B["bases.yml: weekly, on change, on a scan finding"] --> LOCK["Pull request with new base digests"]
    LOCK --> PR
    M --> BUILD["Build once, push by digest to public packages"]
    BUILD --> SCAN["Scan and parts lists"]
    BUILD --> STACK["Stack and browser tests"]
    SCAN --> CAND["Candidate"]
    STACK --> CAND
    CAND --> FULL["Full run: each night and before a release"]
    FULL --> READY["Release-ready"]
    FRAG["changelog.d"] --> RPR["Release pull request"]
    CAND --> RPR
    RPR --> TAG["Tag vX.Y.Z"]
    TAG --> CHECK["release.yml: checks, no build"]
    READY --> CHECK
    CHECK --> OK{"Owner approves"}
    OK --> REL["Signed release.json, chart, notes"]
    REL -. "is read by" .-> DEP["Separate private deployment repository"]
    DEP --> TEST["Stage test: update, smoke test, stage tests"]
    TEST --> OK2{"A person approves"}
    OK2 --> PROD["Production: same digests, backup, update, smoke test"]
```

The dotted line is the only connection to the deployment. It goes from there to here.

### 2.1 Words

| Word | Meaning |
|---|---|
| Image input | Every file outside the list of section 9.3 "no image input". A commit that changes one needs a new build |
| Candidate | A set of digests of one commit that passed `ci gate`, `security gate`, scan, image rules, the stack tests and the short browser tests |
| Release-ready | A candidate that also passed the full run |
| Release commit | The merge of a release pull request. It changes only `CHANGELOG.md`, `releases.json` and `changelog.d/` |
| Image commit | The commit that built the digests. For a release it is an ancestor of the release commit |

### 2.2 Time targets

| Way | p50 (T) | p90 (T) |
|---|---|---|
| Pull request: first red signal | 3 min | 5 min |
| Pull request: all required checks | 10 min | 15 min |
| Pull request that changes the chart, the runner or a sandbox module | 25 min | 30 min |
| Merge to candidate | 10 min | 15 min |
| Tag of a release-ready commit to published release | 3 min | 5 min |
| Start of `release-pr.sh` to published release, if the full run is already green | 10 min | 15 min |
| Full run, until step 3a / later | 30 / 45 min | 60 min |
| Repair: opened pull request to published release, everything included | 70 min | 100 min |

All rows are without the wait for a runner and without the wait for a person. They hold only with a filled Gradle cache. **Without the cache, add 2 to 3 minutes** (measured in the model project: 45 to 66 s only to load the Java dependencies; the rest is compiling, not measured alone).

For comparison, measured in the model project: a normal pull request 9.9 min (p50) and 11.0 min (p90), one with cluster tests 22.3 and 23.5 min, release pull request to published release 22 min (16.5 to 30.2).

---

## 3. Common rules of all workflows

1. The rules of 09, section 5.1 stay: actions pinned to a full commit ID, downloads checked with SHA-256, `persist-credentials: false`, texts of people only through `env`, no `pull_request_target`, no `workflow_run`, no trigger by a comment, no self-hosted runner, reports only as artifacts. This part changes rules 6 to 8 as follows.
2. **Cancel:** an older run is cancelled only on pull requests. On `master` a running run always ends.
3. **Names of the required checks are unique.** GitHub compares only the name of the job. So the jobs are called `ci gate`, `security gate`, `images gate`, `cluster gate`, not four times `gate`.
4. **Every job of a workflow is in the `needs` list of its gate job.** The gate runs with `if: always()`. It accepts `skipped` only for a job that the job `changes` switched off by name. `ci/gate-needs.sh` compares the lists of `ci.yml` and `images.yml` with their jobs. It is also red when no job reads an output of `changes`: then a job was lost together with its entry. A workflow with one job uses this job as the gate. The gate has no other `if`, because GitHub counts a skipped required check as passed.
5. **A required check always starts.** No path filter on a `pull_request` trigger. Exception: `official-samples.yml`, which is no required check (section 4.11). A job without work ends green in seconds.
6. **A test that needs a container, a stack or a cluster never comes from the build cache** (`outputs.cacheIf { false }`). Else a new version of the environment shows an old green result.
7. A test that fails writes its full message into the job log, not only into an artifact.
8. Each job has a time limit. Each download has three tries with a pause; Gradle has six (`gradle.properties`). Maven Central also refuses some CI machines for longer than six tries, with "429 Too Many Requests" (read in the logs of 24 and 25.12.2026). So in CI, `.github/actions/setup-java` sets `MAVEN_CENTRAL_COPY`, and Gradle asks a copy of Maven Central at Google first, then Maven Central. The copy is never asked for a group that starts with `docvault`. If it does not answer at the start of a job, the job uses only Maven Central and shows a warning. If it stops to answer later, the job is red after six tries. Gradle compares each file with the hash in Git as before, and a file that nobody has stops the build. `ci/gradle-base-check.sh mirror` checks all of this except the question at the start. A new hash must be confirmed by Maven Central or the plugin portal itself: `ci/dependency-files.sh` loads the file from there and compares. **No library may ask for a range of versions:** for a range, Gradle asks every repository, so the copy does not help, and the answer changes when a new version comes. `ci/dependency-files.sh` finds each range. The web page of the Quarkus dev mode has such libraries. Nobody starts this mode here, so `docvault.quarkus-service` in `build-logic` leaves this page and its libraries (`org.mvnpm`) out: they have no lock entries and no hashes. No test starts the dev mode. **Docker Hub** refuses CI machines too: without a login it gives only some images in a time to one address, and jobs of GitHub share addresses ("unauthenticated pull rate limit", read in two logs of 26.12.2026). So `ci/foreign-images.sh` loads the foreign images before something starts them. Docker Hub is the first source. After a refusal it is `mirror.gcr.io`, a public copy at Google, always with the digest of `deploy/images.lock` and without a login. The script compares the answer with the digest, and Docker does it again for each part, so another content is refused. On 26.12.2026 the copy had all nine images of Docker Hub in our list. For an image that it does not have, or from `quay.io`, there are three tries more, then the job is red. This is the only place for the rule: the nodes of the test cluster get it from the same script. A computer of a person never changes its settings. After an answer 429 or 5xx `ci/dependency-files.sh` starts again with an empty Gradle home, max two times, after 1 and 3 minutes. Every other fault is red at the first try. No test has an automatic repeat, except at night (section 7.7).
9. Rights start with `permissions: contents: read`. The table below is complete; T-ARC-27 compares it with the files. A right or an environment with "in the job" is for that job only, and a new workflow needs a row first.
10. No workflow needs a function that only a GitHub-hosted runner has. The runner label is one variable: `vars.CI_RUNNER`, and `ubuntu-24.04` when it is not set.
11. **Which run counts as a proof.** A name is no proof: a fork can also have a branch `master`, and any workflow can have a job `ci gate`. So each script that reads a result or an artifact (`merge-check.sh`, `find-candidate.sh`, `release.yml`) asks the GitHub API for all of these, and stops if one is wrong: the path of the workflow file; repository **and** head repository are ours; branch `master`; event `push`, `schedule` or `workflow_dispatch`; result `success`. The commit comes from the event, or for a run by hand from the file in the artifact. No workflow ever reads an artifact of a pull request run. All of them ask one shared script, `ci/trusted-runs.sh`. One exception: before a merge without branch rules (section 12) a person starts `ci/merge-check.sh --pull-request`, which reads runs of the event `pull_request` from our own branches.
12. **A commit that a person types in** must be an ancestor of `master`, with 64 characters. This is checked before the checkout. GitHub also serves commits of forks under the address of this repository.
13. A job with a secret, and each scheduled job, runs only in this repository, not in a fork. Exception: a workflow that also starts on a pull request, without a secret and without a right to write (`ci.yml`, `images.yml`, `security.yml`). Its jobs are required checks, and GitHub counts a skipped one as passed.
14. **A pull request is always compared with `master`**, also when its base is another branch. A changed base starts no workflow and keeps the green checks, and GitHub changes it alone when the lower branch is merged and deleted. So the checks must know the files of the lower branch before that. The full name is `refs/remotes/origin/master`, because a tag can have the short name. `ci/workflow-lint.sh` refuses a workflow that compares with the base of the pull request or uses a short name. When the base is not `master`, `ci/base-check.sh` in the job `changes` is red if the branch does not hold the newest commit of its base: else the run tests a repair that is missing after the change. With `master` as the base an older commit is fine.

| Workflow | More rights | Environment with secrets |
|---|---|---|
| `ci.yml` | none | none |
| `cluster.yml` | none | none |
| `security.yml` | none | none |
| `official-samples.yml`, until `ci.yml` takes over its checks | none | none |
| `codeql.yml` | `security-events: read` in the job `plan`, `security-events: write` in the job `analyze` | none |
| `images.yml`, pull request | none. The base images are public | none |
| `images.yml`, `master` | `packages: write` in the job `build` only; `actions: read` in the job `candidate` | none |
| `bases.yml` | `packages: write` | none |
| `first-push.yml`, until E35-06 | `packages: write` in the job `build` only | none |
| `nightly.yml` | none. From E35-07 `actions: read` in the job `commit`, which finds the candidate; `issues: write` in the job `alarm` only | none |
| `watch.yml`, `pipeline-numbers.yml` | `issues: write`, `actions: read` | none |
| `foreign-scan.yml` | `issues: write` in the job `issue` only | none |
| `ai-quality.yml` | none | `ai-quality` (09, section 5.2) |
| `release.yml` | `actions: read`; `contents: write` in the job `publish` only | `release` in the job `publish` only |

Environments:

| Environment | Permits | Secret | Approval |
|---|---|---|---|
| `release` | Only tags `v*` | Private release key | The owner, for each run |
| `ai-quality` | Only `master` | AI key | The owner, for each run |

For each environment the option "Allow administrators to bypass" is off (GitHub has it on by default). "Prevent self-review" stays off: there is one owner.

### 3.1 Attacks and what stops them

| Attack | What the attacker gets | What stops or limits it |
|---|---|---|
| A stranger opens a pull request with changed workflow files | Code on a throw-away machine, a read-only token, no secret. A green gate that he wrote himself | Pull requests only from people with access (section 5); approval for each outside run; a person merges. Rule 11: his run is never a proof |
| He fills a cache or an artifact | Only the cache of his own pull request (GitHub rule) and an artifact that nobody reads | Rule 11 |
| He reads our caches | Dependencies and compiled classes of public code | No secret and no private file in a cache (4.10) |
| A stolen workflow token with `packages: write` | He can push new images until the job ends. The token is only in jobs on `master` and ends with the job | Nothing finds an image by a tag. A foreign digest is in no `candidate.json` |
| A bad library or build tool, in a job on `master` | **Everything of this job, also the push token, and the content of the image.** "The token comes only in the last step" helps only against simple theft: a process that an earlier step left behind can still read it | Locked and hashed dependencies, 7 days of waiting time, `npm ci --ignore-scripts` with a list of exceptions, no release key in this job. The rest is an accepted risk |
| A bad test library in `ci.yml` on `master` writes a false cache | Each later job that restores it, also with files outside of the folder of the cache. Nothing in an image. A false green on `master` is possible | The build of a release, the full run and `release.yml` restore no cache (4.10, T-ARC-48). Open: the runs of `ci.yml` and `images.yml` on `master`, which a release trusts too |
| **A stolen login of the owner** (for example the token of the command line tool on his machine) | He can merge, set a tag, **approve the environment `release` through the API**, and change every rule here | Only a signature with a key that is not on GitHub and needs a touch (OQ10), and the separate approval on the deployment side. The two approvals must not depend on the same stored token |

---

## 4. Workflows one by one

| Workflow | Trigger | Group (`concurrency`) | Cancel older | Job limit (T) | Budget (T) |
|---|---|---|---|---|---|
| `ci.yml` | Pull request, push to `master`, nightly 02:37 UTC, by hand | Pull request number; else the trigger and the commit | Pull request only | 15 min, `java-fast` and `java-build` 11 min, the jobs `self-tests-...` 10 min, `java-services` and `local-init` 20 min, `ci gate` 5 min | 10 min; on `master` 9 min |
| `security.yml` | Pull request, push to `master`, weekly | same | Pull request only | 10 min | 4 min |
| `images.yml` | Pull request; push to `master`; nightly 02:41 UTC; by hand. Until E35-06 each push starts it, and it ends in seconds without an image input | Pull request number; on `master` one group, until E35-06 the trigger and the commit | Pull request only | 20 min | Pull request 9:00 min; `master` 10 min |
| `cluster.yml` | Pull request | Pull request number | yes | 45 min | 1 min without work, else 25 min |
| `codeql.yml` | At night, if `master` changed; only while public | `master` | no | 30 min | - |
| `bases.yml` | Weekly; change of a base file; by hand (also after a scan finding) | one group | no | 45 min | 10 min |
| `nightly.yml` | Nightly; by hand for one commit | At night one group; by hand the typed commit, so a release never waits for the night of another commit | no | 90 min | 30 min, later 45 min; one job per area |
| `watch.yml` | Daily | one group | no | 10 min | 2 min |
| `pipeline-numbers.yml` | Weekly, Monday 06:41 UTC | one group | no | 10 min | 2 min |
| `foreign-scan.yml` | Weekly, Wednesday 05:17 UTC; by hand | one group | no | 15 min | 90 s, 30.12.2026 |
| `official-samples.yml` | Pull request that changes the list or its script, weekly, by hand | Pull request number, else the commit | Pull request only | 15 min | 1 min |
| `first-push.yml` | By hand, until E35-06 | one group | no | 5 min | 1 min |
| `ai-quality.yml` | By hand | one group | no | 120 min | - |
| `release.yml` | Tag `v*`; by hand (always a dry run) | Tags: one group, `queue: max`. Dry runs: an own group | no | 25 min | 5 min plus approval |

A normal pull request starts at most 20 jobs: 12 in `ci.yml`, 6 in `images.yml`, `security gate` and `cluster gate`. A merge starts at most 19: 12, 1, and 6 in `images.yml`. `ci/test-job-scripts.sh` counts them in the workflows, for a change of a Java module, `ui/` and `docproc/`. Until E35-06, `images.yml` has its six jobs of a pull request on `master` too. One of the 20, `changes` of `images.yml`, only looks for changed browser tests (4.3). Five kinds of jobs come on top, and most changes give them no work: `browser-repeat` (one to five machines) when a browser test changed, `self-tests-...` (three machines) when a script or tool of the pipeline changed, `dependency-files` when a build file, a lock file or the pipeline changed, `local-init` (five machines) when the local stack changed and `made-files` when the made test files changed. All repositories of the account share one limit (40 jobs on the Pro plan, by the GitHub documents). On 02.01.2027, 05:30 to 10:00 UTC, all 40 ran at the same time, and 1 of 10 jobs waited for more than 4 minutes (1356 jobs of 200 runs of this repository). **So two pull requests at the same time, with 40 jobs, are exactly at the limit.** The gates start only after the other jobs, so not all 40 run together. But nothing is left: one job that comes on top, one more kind of job or a third pull request can make jobs wait. The wait can then be longer than the work.

**Why `queue: max`:** without it GitHub keeps only the newest waiting run of a group and cancels the others. A release that waits for its approval holds its group for up to 30 days; a second tag would wait, and a third one, or a dry run, would cancel the second without a message.

### 4.1 `ci.yml`

| Job | Runs | When |
|---|---|---|
| `changes` | `ci/changes.sh`: prints which jobs have work. An unknown path switches on **all** jobs. Before it, `ci/base-check.sh` (section 3, rule 14) | always |
| `static` | Format, lint, wrapper check, the self-test of the job filter and the gate, `ci/self-tests.mjs`, `changelog` (section 8.4), question sets (part 06, section 18.1), consistency of the documents | always |
| `self-tests-checks`, `self-tests-runs`, `self-tests-release` | The self-tests of the scripts in `ci/` and of `tools/`, each in one of the three jobs. Those of the scans are in `security.yml` | The files that these tests start, copy or read: scripts in `ci/`, `tools/`, `.github/workflows/`, and single files that a release reads |
| `java-fast` | Build of all modules and `testFast` with `arch`, both on a machine where Docker is stopped; OpenAPI check | All Java modules, `arch/`, `stack-tests/`, `fake-ai/`, `build-logic/`, `gradle/`, the Gradle files at the top level; and what `arch` reads: `docs/`, `design/`, `changelog.d/`, `*.md`, `ui/`, `e2e/`, `web/`, `docproc/`, `tools/`, `testdata/`, `deploy/`, `ci/`, `.github/`, `.gitignore`, `.dockerignore`, `LICENSE`, `NOTICE` |
| `java-build` | The checks of the build itself, all in `ci/gradle-base-check.sh` or `:build-logic:check`. Always: two builds give the same jar bytes. Only with the switch `build-rules`: the tests of `build-logic` with their planted faults, its own rules, and the new start of `arch` after a changed file | All Java modules, `arch/`, `stack-tests/`, `fake-ai/`, `build-logic/`, `gradle/`, the Gradle files at the top level, `ci/gradle-base-check.sh`, `ci/tools.lock`, `ci/changes.sh`, `ci/changes.paths`, `ci/gate.sh`, `.github/actions/`, `ci.yml`. `build-rules`: the same without the modules, `stack-tests/` and `fake-ai/` |
| `java-services`, in three parts at the same time | `testServices` | All Java modules, `arch/`, `stack-tests/`, `fake-ai/`, `build-logic/`, `gradle/`, the Gradle files at the top level, `testdata/`, `deploy/postgres/`, `deploy/keycloak/`, `deploy/ops/*.sql`, `deploy/images.lock`, `docs/architecture.md`, `docs/spec/README.md`, `docs/spec/02-data-model.md` and `docs/spec/09-build-deploy-operate.md` (their lists of tables, columns and rights), `ci/`, `.github/actions/`, `ci.yml` |
| `java-services-parts` | `ci/java-services.mjs compare`: each compiled test class ran in exactly one part | The same as `java-services` |
| `dependency-files` | Writes `gradle/verification-metadata.xml` and all Gradle lock files again with an empty Gradle home. Red if one is different or a library asks for a range of versions; the new files are then an artifact. Planted wrong hashes, missing lock entries and a range | `gradle/`, `build-logic/`, `gradle.properties`, each `build.gradle.kts`, `settings.gradle.kts` and Gradle lock file, `ci/`, `.github/actions/`, `ci.yml` |
| `local-init`, in five parts at the same time: `rules`, `runs`, `login`, `stack`, `windows` | `ci/test-local-init.sh` on Linux with Docker (`runs`), and in Git Bash on Windows, where a small program stands for Docker (`windows`). The four parts on Linux build our images with `ci/build.sh`. `ci/test-local-stack.sh` starts `compose.yml` and checks users, rights, secrets, networks, TLS, the logs, a second run of `db-init` and `migrate`, the keys, versions and locks of the S3 storage (`rules`), and with `ci/dump-stream-cases.sh` and `ci/backup-cases.sh` that the dumps of both databases go locked to S3 without a file, with `ci/backup-object-cases.sh` that new objects and the delete list are copied, with `ci/backup-stop-cases.sh` that only a person ends a stop, and with `ci/backup-keep-cases.sh` that old backups go only after the new dump was read back, and with `ci/log-clean-cases.sh` that the clean-up of the access log deletes only old lines (`runs`). `ci/test-signatures.sh` (`runs`) tests the job `signatures` without the internet, with `ci/signatures-in-container.sh` in the image of ClamAV. `ci/test-keycloak-realm.sh` (`stack`) fills the realm template, loads it into Keycloak, tries the login and, with `ci/accounts-right-cases.sh`, what `docvault-accounts` can and cannot do. `ci/test-stack.sh` (`stack`) starts all services, leads the clients of `web` and `vault-service` to wrong certificates with `ci/tls-cases.sh`, makes a user, runs `testStack` and looks for names and passwords in the logs. `ci/test-restore.sh` (`login`, about six and a half minutes) fills a second stack, makes two backups and restores the first one with the cases of `ci/restore-cases.sh` and `ci/restore-check-cases.sh` (T-OPS-25). `login` needs 10 to 12 minutes now, above the 9 minutes of the rule in this section, and the move of a row is still open. `ci/test-keycloak-update.sh` (a step of `login`, 3 minutes, so on a pull request only after a change of `deploy/images.lock`, `deploy/keycloak/`, the script or `ci/keycloak-login.sh`; the night run always does it) starts the Keycloak before (`keycloak-before` in `deploy/images.lock`), makes a user with a second factor, and starts the Keycloak of today on the same database: this user logs in as before, the app gets the same `sub`, and `docvault-accounts` deletes the user after the step by hand | `deploy/local/`, `deploy/images/`, `deploy/ops/`, `deploy/signatures/`, `stack-tests/`, `vault-service/src/main/resources/db/migration/`, `deploy/postgres/`, `deploy/keycloak/`, `deploy/images.lock`, `.gitignore`, `.github/actions/`, `ci/local-parts.sh`, `ci/local-parts.list`, `ci/test-local-init.sh`, `ci/test-local-stack.sh`, `ci/dump-stream-cases.sh`, `ci/backup-cases.sh`, `ci/backup-object-cases.sh`, `ci/backup-keep-cases.sh`, `ci/backup-stop-cases.sh`, `ci/log-clean-cases.sh`, `ci/test-restore.sh`, `ci/restore-cases.sh`, `ci/restore-check-cases.sh`, `docs/runbooks/R03-restore.md`, `ci/test-signatures.sh`, `ci/signatures-in-container.sh`, `ci/planted-faults.sh`, `ci/tls-cases.sh`, `ci/tls/`, `ci/test-keycloak-realm.sh`, `ci/accounts-right-cases.sh`, `ci/keycloak-login.sh`, `ci/test-stack.sh`, `ci/test-keycloak-update.sh`, `ci/build.sh`, `ci/changes.sh`, `ci/changes.paths`, `ci/gate.sh`, `ci.yml` |
| `ui` | For each npm project that exists (`ui`, `e2e`), `ci/npm-projects.sh`: `npm ci --ignore-scripts`, then the npm scripts `typecheck`, `lint`, `test` and `build`. `e2e` has nothing to build: there `build` loads the configuration and lists the tests of each project, without a browser. Size check. An install script runs only if `ci/npm-install-scripts.allowed` names its package. Then `ci/test-browser-frame.sh` tests the frame of `e2e` with a real browser and the local CA (sections 7.1, 7.2 and 7.7) | `ui/` with the OpenAPI file, `e2e/`, `docs/spec/README.md` (its lists of codes), `docs/architecture.md` and `docs/spec/08-user-interface.md` (the promises), `vault-crypto/src/test/vectors/suite-1.json` (its test values), `design/brand/tokens.css`, `design/reference/index.json`, `deploy/images.lock`, `deploy/local/init.sh`, `ci/`, `.github/actions/`, `ci.yml` |
| `build-test` | `ci/test-build.sh` runs the build of the outputs in a copy of the commit: a wrong JDK or Node, a changed file and a planted use of a document stop it, and a second run does no work again | The same paths as `images gate` (section 4.3) |
| `made-files` | `ci/made-files.sh`: `tools/test-files` writes the files of `testdata/made/` again, byte by byte. Red if one is different; the new files are then an artifact. Ruff and the self-test of the script | `testdata/made/`, `tools/test-files/`, `ci/made-files.sh`, `ci/tools.lock`, `ci/changes.sh`, `ci/changes.paths`, `ci/gate.sh`, `.github/actions/`, `ci.yml` |
| `docproc` | `ci/docproc.sh`: installs `docproc/requirements.txt` and `docproc/dev/requirements.txt` with hashes, then Ruff, mypy and pytest. Ruff and mypy also read `deploy/images/docproc-root.py`. `ci/docproc.sh image` runs the same tests inside of the finished image, in `images.yml`, and there also those with the real `clamscan` and small rules. The tests also start Java: the code of `vault-crypto` and `job-contract` (T-CRY-03) and the installed gateway | `docproc/`, `job-contract/`, `vault-crypto/`, `gateway/`, `gradle/`, `build-logic/`, `testdata/`, `ci/`, `.github/actions/`, `ci.yml` |
| `ci gate` | Result of all jobs above. It does not wait for the other gates: GitHub asks for all four before a merge (section 5) | always |

The exact list is `ci/changes.paths`. This table and that file change together.

**`java-build` is beside `java-fast`.** One job for both needed 485 to 885 s of its 900 s in 184 green runs of 01. and 02.01.2027 (until 07:00 UTC), and one run was stopped. In 21 more green runs, the tests of `build-logic` came from the cache: 365 to 622 s. What each check protects, and why it starts when it must:

| Check | Protects | Starts |
|---|---|---|
| Two builds give the same jar bytes | A release can be compared with its source | With each Java file, resource, library or plugin: each of them can bring a time, a path or another order into a jar |
| Tests of `build-logic` | A wrong format, a warning, an Error Prone finding, a missing tier or test stops the build | With `build-rules`: they use small builds of their own, the plugins, the catalogue and the hashes, and no module |
| `build-logic` keeps its own rules | The same rules for the plugins themselves | With `build-rules`: it changes only files of `build-logic` |
| A changed file starts `arch` again | A rule never answers from an old result | With `build-rules`: `arch/build.gradle.kts` says which files `arch` reads, and the test of one rule shows it. The changed Java file is a planted one, so a pull request that moves a package cannot break this check |

- The fast tests run once, with Docker stopped. A second full run only for this needed 85 to 152 s. They always run (`--rerun`): a result from the cache says nothing about Docker. The step is red when a result is an old one, and when Docker answers before or after the tests. `ci/test-job-scripts.sh` plants each of these faults.
- The log names each class of `testFast` when it starts. So a stopped job shows what ran.
- The same steps in 38 runs of 02.01.2027 needed 226 to 413 s for `java-fast`, and 249 to 396 s for `java-build` with all its steps. This is a sample, and the first two real runs of `java-build` needed 369 and 411 s, because it starts cold. The limit of 11 minutes is more than 1.5 times the longest one. When a run needs more than 7 minutes, a step moves or gets faster, and the limit stays.

**The self-tests have own jobs.** In `static` they needed 10 to 15 minutes, and one run was stopped by its time limit (26.12.2026). They do not depend on the product, so most changes do not need them.

- A self-test runs when its script, its cases or a file that it reads changed, and each night. One change starts the whole job of this test.
- `ci/self-tests.mjs` runs in `static`, so in each run. It is red when a self-test is in no job or in two, and when a file in `ci/` or `tools/` that a test names or imports has no row for its job in `ci/changes.paths`. It cannot see what a test reads in other folders. These rows are written by hand, and the night run is the net below them. It is also red when a self-test in `ci/` makes a Git repository without `ci/quiet-git.sh`. This file switches off the clean-up that Git starts in the background after a commit. Else Git can still write there when the test deletes the folder.
- The self-test of the job filter and the gate stays in `static`: this filter decides if the other ones run.
- In `ci/test-release-check.sh`, a planted fault starts only the small group of cases that holds its case, in a copy of one small repository with only the files that a release reads. A planted fault that starts no case is red. With all cases of its group and all files of the commit, this script needed 335 s and its job reached the limit (01.01.2027).
- A job stays below 6 minutes. Above that, a step moves to another job, together with its rows.

**The parts of `local-init`.** `ci/local-parts.list` says which script runs in which part. A part starts all its scripts, also after a red one, and prints the time and the number of cases of each.

- A new case goes into a script that is there, or into a file `ci/<name>-cases.sh` that such a script reads. A case about a setting belongs to `rules`. A case that starts a job or the whole stack belongs to `runs`.
- A new script gets one row in `ci/local-parts.list` and one in `ci/changes.paths`. `ci.yml` does not change. Exception: `ci/test-keycloak-update.sh` is a step of its own with the switch `keycloak-update`.
- `ci/local-parts.sh check` runs in `static`. It is red when a part has no job or a job no part, when a script or a file with cases has no row in `ci/changes.paths`, and when no script reads a file with cases. The gate needs `local-init`, and this is green only when each part is green.
- When a part needs more than 9 minutes, a row moves to the other part. One more part on Linux needs a reason, because all jobs share one limit. The reason for `login`: the realm, the restore, the whole stack and the update of Keycloak together need more than 9 minutes. The realm is in `stack`, because with the restore and the update it needed 13 minutes (02.01.2027). Each part builds the images itself (about 2 minutes): one build for both would make them wait for one more job.

**The night run is the second net.** The green run of a pull request is the proof of its tree. A push to `master` tests only the files since the push before it. When somebody stops that run, no later push tests its files again. So `ci.yml` and `images.yml` also start each night for the newest `master`, with all jobs and all steps, whatever changed. A push never cancels this run, because each trigger has its own group. A person starts the same by hand, for example before a release. `ci/watch.sh` reports a red or missing night run in the issue "Pipeline watch" (4.7). The changelog gate and the repeat of new browser tests need a change, so they have no work.

`security.yml` has the same gap for the scans that depend on the changed files. Its weekly run closes it, because there each scan runs. The secret scan reads the whole history in each run. `cluster.yml` runs only on a pull request.

**The parts of `java-services`.** In one job the tests needed 11 to 14.5 minutes (measured on 26.12.2026). In two parts the first one needed 16 to 19.5 of its 20 minutes again (31.12.2026). Nearly all of this time is in `vault-service`, so the job is split by package and not by module. Most of it are real starts: tests start the built service dozens of times, and an empty S3 storage needs 11 seconds until it takes a file. SeaweedFS has no setting for that. Before the tests, each part needs about 2 minutes for the machine, the images and the build.

- `ci/java-services.parts` lists packages of `vault-service`, each with its part, 2 or 3. Part 1 runs everything that is not in this list, and the other modules. So a new class or package always runs, without a change here.
- Each part prints its compiled test classes and those with a result. `java-services-parts` compares them. It is red when a class ran in no part or in more than one, when a part has no test, and when the list names a package twice or one without a test class. It starts from the compiled classes, so it also finds a class that Gradle left out.
- The check of the configuration cache runs once, in part 3.
- No part needs more than 12 minutes, 60 % of its limit. When one comes near and another one has room, a package moves. When all are near, first look for waste, then add a part. The list holds the measured seconds.

### 4.2 `security.yml`

One job, `security gate`. It runs the scripts of 09, section 6, one after the other: `secret-scan`, `file-guard`, `semgrep`, `dependency-scan`, `workflow-lint`, `licence-check`, `private-mode-check`. Each step runs also after a red one, so one fault never hides another. The job ends red if any step was red. One job instead of six saves five starts of a machine.

`secret-scan`, `file-guard` and `workflow-lint` always run. The other steps run when one of their inputs changed, and always on `master` for a commit with an image input, and weekly. So a pull request with only documents, and a release commit, need about 1 minute (T).

The secret scan also fails when the number of scanned commits is 0.

The step `scan-tests` runs the self-tests of the scans, `ci/test-scans.sh`. It has work when `ci/`, `.gitleaks.toml`, `deploy/images.lock` (the image of Semgrep) or `security.yml` changed, and weekly. The last step gives the results of all steps to `ci/gate.sh`: a step that was skipped without an order is red, like a job in `ci gate`.

### 4.3 `images.yml` on a pull request

Six jobs: `image-checks`, `browser-set` (two machines), `component-page` and `changes` at the same time, `browser-repeat` after `changes`, then `images gate`. The last one is the required check. It is red when one of the others, or one part of them, is red, cancelled or skipped. `image-checks`, `browser-set` and `component-page` always start, and without work they skip only their steps. Only `browser-repeat` may be skipped, when `changes` switched it off by its name. No push, no artifact with an image, no secret. It has work for each image input (section 9.3), `docs/spec/08-user-interface.md` (the CSP), `design/mocks/` and `design/reference/index.json`. For all other changes it ends in seconds.

| Step | Work | Budget (T) |
|---|---|---|
| Machine, checkout, JDK, Node, Gradle cache | | 30 s |
| Build | `ci/build.sh` builds all outputs and images and pushes nothing | 75 s |
| Checks without a browser, all at the same time | `ci/image-rules.sh` checks the rules of each image, and `ci/test-image-rules.sh` plants a fault for each. `ci/test-images.sh` starts `vault-service` with a database and the tools of `ops-tools`. `ci/docproc.sh image` runs the tests of `docproc` inside of its image, in two containers at the same time. `ci/test-web.sh` tests the headers of `web`. `ci/test-web-proxy.sh` tests how `web` forwards `/api` to a small test service, and that no body reaches a file. `ci/image-scan.sh` scans the images and writes the parts lists. Its finding and an old database are only a warning, because the merge does not wait for them; a scan that did not run is red. | 170 s |
| Component page, in its own job after its own build | `ci/component-page.sh` puts the component page into `web` in the place of the start page, opens it in the browser, and keeps the pictures as the artifact `component-pictures` (08, section 15.2). It also makes the unlock key there (01, section 8.5) | 120 s |
| Look into the images, in the job of the component page | `ci/push-check.sh` looks for everything that must stay private (section 9.6, rule 2), and `ci/test-push-check.sh` plants a fault of each kind | 90 s (the team lead decided it on 26.12.2026: every file is searched, also those of a package), and 60 s for the faults |
| Browser set, in its own job with two parts, each after its own build | `ci/browser-set.sh --part` starts the whole stack and runs the browser tests `@pr` of this part with three workers (sections 7.1 and 7.3); their reports and pictures are a file of the run. The time counts from the start of the stack. With two workers it was 4:40 and 4:56 for part 1 and 4:28 and 5:26 for part 2 on 31.12.2026, and 5:19 and 5:52 two days later ([run](https://github.com/artyomsv/scrivener/actions/runs/53278606621)), and on a slow one part 2 needed 7:02 ([run](https://github.com/artyomsv/scrivener/actions/runs/53272158905)). Above its limit a part has a warning and is not red. Measured with three workers: 3:05 to 4:12 for part 1 on four machines ([run](https://github.com/artyomsv/scrivener/actions/runs/53286123595), [trial](https://github.com/artyomsv/scrivener/actions/runs/53286162751)), and 5:27 and 5:45 ([run](https://github.com/artyomsv/scrivener/actions/runs/53288160086)) for part 2 on faster ones. On a slow one part 2 needed 6:57, still with the folder `unlock`, which part 1 has now ([run](https://github.com/artyomsv/scrivener/actions/runs/53284122499)) | 4:45 min for part 1, which has the marker search after it; 7:30 min for part 2. On a slow machine a part at its limit brings the job to about 12 min, without reserve, so the warning comes from 90 % on |
| Smoke test, in part 1 | `ci/test-smoke.sh` runs `deploy/smoke.sh` against the stack of the browser set, and plants a fault for each of its exit codes (section 11.5) | 30 s |
| Repeat, in its own job after its own build, only when a pull request has a new or changed browser test | `ci/browser-set.sh --start` starts the stack, and `ci/repeat-browser-tests.sh` runs these tests 10 times, divided onto one to five machines (section 7.7) | 60 s, max 180 s on each machine |
| Marker search, in part 1 | `ci/search-stack.sh` tries the values of a stolen copy on two vaults, sends markers to the stack, runs the backup job two times and searches the copy (part 10, section 7.2). Then it stops the stack and searches its logs and disks (part 10, section 8). It also tests the search program. Measured on 31.12.2026: 32 and 45 s for the step at first, 73 and 97 s with the files of 50 MB. Since then the storage stops two times, and each time the test waits 30 s for L83 (part 10, section 8): 132 s ([run](https://github.com/artyomsv/scrivener/actions/runs/53007935290)) and 146 s ([run](https://github.com/artyomsv/scrivener/actions/runs/53013027509)). The job then needed 8:30 and 9:41. The stolen copy takes 33 to 43 s of it since 01.01.2027: 175 s for the step ([run](https://github.com/artyomsv/scrivener/actions/runs/53063174327)), then 196 s ([run](https://github.com/artyomsv/scrivener/actions/runs/53065563742)), and up to 238 s on other machines (51 runs of 01. and 02.01.2027: 167 to 238 s, the middle 193 s). The stolen copy uses all cores and grows with the rows that the browser tests leave, so the limit of 180 s became 240 s. Before, the budget was 30 s, and no run with the files kept it | 240 s |
| Planted faults of the browser tests, in the job of the component page | `ci/browser-set.sh --faults` starts a stack. With each of two faults in the image `web` the test of the start page must be red, and the reports of a red login hold no secret (section 7.1). Until 02.01.2027 part 1 of the browser set did this | 120 s with the start of the stack (T) |
| Proof of an export, in the job of the component page, with the same stack | `ci/export-proof.sh` makes the parts of the stack small, loads an export, reads it with a program that knows only its `README.txt`, and searches the containers while a part is on its way, after it and after the stop (part 10, section 8). Measured on 02.01.2027: 33 to 59 s for the step. The two parts of the browser set have no room for it | 120 s (T) |

- `ci/timed.sh` writes the time of each step and check into the summary, and a warning when all took more than 9 minutes. The aim is 9:00 minutes for half of the runs (decision of the owner, 26.12.2026; before, it was 7:30, and first 7). The reason is the ten measured times below: the middle is 8:06, and all are below 9:00. Measured on 25.12.2026 without a cache of Gradle: 9:46 and 10:06, with 151 and 158 s for the build. The job before it did one check after the other and needed 11:44 to 12:10 with a cache.
- **A new check without a browser** is one more line in the workflow. It needs own ports, folders and names of containers, because all of them run at the same time. They also slow each other down. So a case waits for a sign, for example a line in a log, and never for a fixed time. Its longest wait is far above the normal time.
- **`ci/test-build.sh` is not here.** It builds in its own copy of the commit and needs no image, but much of the machine. So it is the job `build-test` of `ci.yml` (4.1), next to this one.
- **The component page has its own machine.** It has four browser tests at the same time, one for each core, so nothing can run next to it. With all steps on one machine, two runs of 25.12.2026 needed 7:57 and 8:31, and the component page 2:04 of it. The job `component-page` builds the images of the same commit again, with the same `ci/build.sh` and the same fixed versions, because no image may travel as an artifact (09, section 1, rule 4). The other checks of `web` run on the images of `image-checks`. The cost: about 1:20 more machine time per run. Measured in 5 runs of 25.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51837758877)): the slower job and `images gate` together needed 6:20, 6:52, 7:07, 7:10 and 8:09. So the middle is 7:07, without the wait for a machine. With this wait, from the first start to the end, it was 7:55 to 11:40.
- **The repeat has its own machine**, the job `browser-repeat`. In 4 of 10 runs of 25.12.2026 it needed 2:07 to 2:18 more in `image-checks`. Without such a test it does not start. With more tests, two to five machines share the 10 runs (section 7.7). Two runs of 26.12.2026 with only green tests were red on one machine, because 13 and 10 tests needed more than 180 s. On the same day, 22 tests were too many for three machines: 3 runs needed 118 and 140 s, and 4 runs more than 180 s. Five machines with 2 runs each need about 80 to 100 s for them, by calculation.
- **The old aim of 7:30 was not reached.** The first 10 runs with a full cache on 25.12.2026, the slower job and `images gate` together, without the wait for a machine: [6:45](https://github.com/artyomsv/scrivener/actions/runs/51856085667), [7:23](https://github.com/artyomsv/scrivener/actions/runs/51856616055), [7:48](https://github.com/artyomsv/scrivener/actions/runs/51856325079), [7:52](https://github.com/artyomsv/scrivener/actions/runs/51857198657), [7:53](https://github.com/artyomsv/scrivener/actions/runs/51856619493), [7:59](https://github.com/artyomsv/scrivener/actions/runs/51856616825), [9:34](https://github.com/artyomsv/scrivener/actions/runs/51856165279), [9:43](https://github.com/artyomsv/scrivener/actions/runs/51856928425), [9:59](https://github.com/artyomsv/scrivener/actions/runs/51856934625), [11:12](https://github.com/artyomsv/scrivener/actions/runs/51856924837). The middle is 7:56. The last four had the repeat in `image-checks`. Most of the time goes to the checks without a browser (3:15), the browser set (2:24) and the build (1:09). Without the repeat, the middle of these runs is about 7:45.
- **With the own job for the repeat, the aim of 9:00 is reached.** The first 10 green runs with a full cache after its merge, 26.12.2026, counted in the same way, without repeated runs: [7:05](https://github.com/artyomsv/scrivener/actions/runs/51889055019), [7:16](https://github.com/artyomsv/scrivener/actions/runs/51890693940), [7:25](https://github.com/artyomsv/scrivener/actions/runs/51889064776), [7:30](https://github.com/artyomsv/scrivener/actions/runs/51888905349), [8:01](https://github.com/artyomsv/scrivener/actions/runs/51891049645), [8:12](https://github.com/artyomsv/scrivener/actions/runs/51889662938), [8:13](https://github.com/artyomsv/scrivener/actions/runs/51889092324), [8:33](https://github.com/artyomsv/scrivener/actions/runs/51890199609), [8:45](https://github.com/artyomsv/scrivener/actions/runs/51888636768), [8:56](https://github.com/artyomsv/scrivener/actions/runs/51888644972). The middle is 8:06, and all 10 are below 9:00. The old aim of 7:30 was still not reached: 3 of 10 were below it. In each run `image-checks` was the slowest job, so the repeat costs no time any more. The middle is not better than before, because `image-checks` itself needed 6:59 to 8:50.
- **The parts of the browser set.** Until 31.12.2026 the browser set, the smoke test and the marker search ran in `image-checks`, after the checks without a browser. The job then needed 830 to 1217 of its 1200 seconds, and the limit stopped it several times without a red test. The same code needed 5:36 on one machine and 8:41 on another one for the checks without a browser. Nearly all steps were slower there together, also the build, but not the download of the images. So the reason is the machine that GitHub gives. Now three machines share the work, and they do not wait for each other:
  - `ci/browser-set.parts` lists folders of `e2e/tests` that part 2 runs. Part 1 runs everything that is not in this list. So a new file or folder always runs, without a change here.
  - Part 1 also runs the smoke test and the marker search. Part 2 runs the tests with `@serial` and the 12 red tests of `--open-vaults` (section 7.3). Each of them needs one stack and brings its own data. The planted faults and the proof of an export have a third stack in the job `component-page`, which has built the images already. So they need no job more.
  - Each part gives the names of all browser tests and of those that ran. `images gate` compares them with `ci/browser-set.mjs compare`. It is red when a test ran in no part or more than once, when a part ran no test, and when the parts did not see the same tests. It starts from the list of Playwright, so it also finds a test that no part started.
  - Each part checks its own reports (section 7.8) and keeps them as `browser-set-reports-1` and `browser-set-reports-2`.
  - The tests of `docproc` ran on one core for 1:30 to 4:30 minutes after all other checks had ended. Now two containers share the files; `ci/docproc.sh` names those of the first one, and the second one runs all others. It is red when both together did not run as many tests as pytest finds.
  - No part needs more than 12 minutes, 60 % of its limit. When one comes near and the other one has room, a folder moves. When all are near, first look for waste, then add a part. `component-page` keeps the same 12 minutes.
  - **A warning comes before a limit.** From 90 % on, `ci/browser-set.mjs time` warns for a part and `ci/timed.sh --sum` for a whole job: 10:48 of 12 minutes, 8:06 of 9. Not from 80 %, because a slow machine needs 40 % more time for the same tests, and a warning in each second run is read by nobody. The warnings are on the page of the run. The author of the pull request reads them there before a second person looks at it, and writes the numbers into an open issue about the time of the browser tests, or opens one.
  - **Room, 02.01.2027.** Before the change, the 51 green runs of two days needed 9:04 to 13:18 for the whole job of part 1, the middle 10:39; part 2 needed 7:12 to 11:21. With the change, five runs needed 7:20 to 9:54 for part 1, 7:49 to 9:51 for part 2 and 6:21 to 9:19 for `component-page`. In these runs the build took 51 to 92 s, because no product file had changed. With the slowest values of these days, among them a build of 164 s, part 2 needs about 11:15, and part 1 and `component-page` up to about 11:35, by calculation. So on the slowest machine about 17 to 20 % more tests have a place. When the 12 red tests do not run, part 2 has room for about 45 %, and part 1 for no more than before. The tests grew by 20 % in the last two days, so at this speed the room lasts for days and not for months. The next step is due now: a decision about the 53 tests that repeat a test in German: they need 120 of the 900 seconds, and by the table of section 7.6 both languages belong to the full run.
  - **Why not a third part.** It needs about 4 minutes of a machine for the build and the stack, and one job more. The account reached its 40 jobs on 02.01.2027, and 1 of 10 jobs waited for more than 4 minutes (section 4). Images built once and given on would save 1 to 2.5 minutes in each job, but no image may travel as an artifact (09, section 1, rule 4). Only to move folders is not enough: with two workers, the work of the two parts together is more than 2 times 12 minutes on the slowest machine, by calculation.
- **The browser steps run alone.** A new container gives the machine a new network card, and Chromium stops its loads then. The stack of the browser set is the last one, because it keeps running for the smoke test and the marker search. The same is true for the stack of the planted faults and the proof of an export. The last of them stops it.
- **Of `testStack` only the marker search and the proof of an export are here**, the tests with the tags `search` and `export`. All others run with their own stack in `local-init` (4.1), also for changes that touch no image.
- **From step 3b this budget needs the ready base images.** They are public, so each pull request can pull them. Without them it would build `docproc-base` again: 5 to 10 min more (T).
- The scan stays here until the job `scan` on `master` exists (4.4).
- **`images gate` is a required check on GitHub** since 26.12.2026. `ci gate` does not wait for it, so each one can run again alone. On `master` GitHub asks for nothing. There a release asks for it: `ci/merge-check.sh` reads each row with `master` in `ci/required-checks`. From E35-06 `images gate` runs only on a pull request, and its row gets `-`.
- Until E35-06 the same jobs also run for each commit on `master`, as the job `images` of `ci.yml` did before. They push nothing there either.

### 4.4 `images.yml` on `master`

| Job | Needs | Work | Budget (T) |
|---|---|---|---|
| `build` | - | Same steps until the image rules, without any cache of GitHub (4.10). Then, as the last step, `ci/push-check.sh` (section 9.6) and the push by digest. Output: the list of digests | Not measured |
| `scan` | `build` | `ci/image-scan.sh` for all images, one after the other with one download of the scanner database; a parts list (SBOM, CycloneDX) per image. Measured: 21 to 29 s for the database, 1 to 4 s to read one image | 2.5 min |
| `stack` | `build` | Pull **by digest**, stack, `testStack` short set, browser set `@pr` | 5 min |
| `candidate` | `scan`, `stack` | Waits for `ci gate` and `security gate` of the same commit (`ci/merge-check.sh --wait <minutes> <commit>`), then writes `candidate.json` | 1 min |

`scan` and `stack` run at the same time, so the sum is the time of `build` + 5 + 1 min. The aim of 10 min for the whole way (2.2) was made for a `build` of 4 min with a cache. It gets a new number after the first measurement. A scan finding does not stop the tests, but there is no candidate.

- **One group for `master`.** GitHub keeps one waiting run and drops an older waiting one. A dropped commit has no candidate; the next one has. A person can start the build of one commit again by hand, only from `master` (rule 12 of section 3).
- **A red `stack` without a change in the code:** a person may repeat it once. `candidate.json` holds the number of the attempt; an attempt above 1 counts as an unstable test (7.7). A second red run is a fault, not bad luck.
- The `push` trigger ignores the paths of section 9.3 "no image input". So a commit with only documents, or a release commit, never replaces a waiting build. This is the only path filter on a trigger; it is no required check. The filter comes with E35-06. Until then the trigger has none, each commit starts the job, and T-ARC-29 compares only the other places.

`candidate.json` is the only file of the workflow artifact `candidate-<commit>` (90 days, T). The name helps to find it and is no proof:

```json
{
  "candidateVersion": 1,
  "commit": "<64 hex characters>",
  "run": 0,
  "attempt": 1,
  "images": [{ "name": "web", "digest": "sha256:<64 hex>", "builtFrom": "<64 hex characters>" }],
  "bases": [{ "name": "base-web", "digest": "sha256:<64 hex>" }],
  "checks": { "scan": "passed", "imageRules": "passed", "stack": "passed", "browser": "passed" }
}
```

The candidate has no signature. Its proof is the run that made it, checked by rule 11 of section 3. After 90 days GitHub deletes the artifact; then the commit is no candidate any more and must be built again.

### 4.5 `cluster.yml`

On a pull request: one job, `cluster gate`. It builds our images itself and pushes nothing. The filter of `ci/changes.sh` has two names for it:

| Name | Steps | Paths |
|---|---|---|
| `cluster` | `ci/test-chart.sh`: `helm lint`, kubeconform with schemas from the repository, the rendered text of the chart, and planted faults, one for each core at the same time. It starts no cluster | `deploy/helm/`, `sandbox-*/`, `gateway/`, `deploy/images.lock`, `ci/test-chart.sh` and its `ci/chart-*` files, `ci/tools.lock`, `ci/changes.sh`, `ci/changes.paths`, `ci/gate.sh`, `.github/actions/`, `cluster.yml` |
| `chart-install` | `ci/build.sh`, then `ci/test-cluster.sh`: a cluster of kind with two nodes and Calico, each network path of part 09, section 15, before and after the rules, the chart with its bundled services, a new release in two stages, and its two backup jobs and `log-clean` | `deploy/helm/docvault/`, `deploy/images.lock`, `ci/test-cluster.sh`, `ci/calico.yaml`, `ci/chart-paths.txt`, `ci/chart-release.json`, `ci/tools.lock`, `ci/changes.sh`, `ci/changes.paths`, `ci/gate.sh`, `.github/actions/`, `cluster.yml`. Not our images with their scripts: it is slow, so a fault that comes from there is seen with the next change of the chart |

- **Calico:** its file with objects is `ci/calico.yaml`, unchanged, because its server did not always answer. `ci/tools.lock` has its source and its hash, and the test stops when the file is different. `deploy/images.lock` has its images by digest. The test writes these digests into the objects and stops when one image has none. All three files start the cluster again, so a new version really runs the tests.
- `testKubernetes` comes with its first test (E17-27). From then the runner, the sandbox modules and the gateway also start the cluster.
- **`cluster gate` is a required check on GitHub** since 26.12.2026. It does not run on `master`, so a release does not ask for it. Two merges that break the chart only together are not seen there, and today no night run has a cluster job either. The next pull request with a change of the chart sees it. From E17-28 `nightly.yml` has cluster jobs.
- The other clusters (Cilium, and one that enforces no rules) run in `nightly.yml`.

This is the slowest check: in the model project the cluster tests alone need 19 to 20 min, and the start of the cluster with its network plugin about 1 min (measured). The job builds its images itself, about 3 min (T).

### 4.6 `nightly.yml`, the full run

It takes the newest candidate, or the commit that a person names, and pulls its digests. The artifact names the full commit; the run belongs to the newest `master`, so its own commit ID says nothing. **If the newest candidate already has a green full run, only `image-rescan` runs.**

**Until E35-07 there is no candidate.** Then it takes the newest commit of `master`, or the typed one. Each area builds the images of this commit itself with `ci/build.sh`, because no image may travel as an artifact (09, section 1, rule 4). All areas run each night, `image-rescan` scans these images, and `images` in `full-run.json` is `null`. From E35-07 it is a list of `name` and `digest`, as in `candidate.json`. So no run with `null` can prove a release (section 10.2).

| Job | Content | From step |
|---|---|---|
| `commit` | `ci/full-run-commit.sh`: the commit of the run. A typed one is refused before its checkout if it is not a full ID on `master` | 2a |
| `browser-full` | First `ci/browser-set.sh` as on a pull request, then all browser tests with `ci/full-browser-set.sh`, section 7.6, in the full Chromium, in Firefox and in WebKit. Tests with `@serial` run alone after the others: in the headless shell of Chromium, in Firefox and in WebKit. Before the stack starts, `ci/component-page.sh <new folder> firefox webkit` enters a new vault code in the other two (7.4). When it is red, the job is red and keeps its reports as `full-component-reports`, and the stack and all browser tests still run | 2a |
| `stack-full` | Full `testStack` set, `crash`, `canary`, `stolen-copy` | 2a, grows |
| `restore` | Restore test T-OPS-03 | 2f |
| `cluster` | Update from the last release and way back (T-OPS-06); from step 3a Cilium and the open cluster | 2f |
| `size-and-speed` | Numbers of 10, section 15. Reports only | 3b |
| `image-rescan` | Scan of the digests of the last release and the newest candidate | 2a |
| `signatures` | `ci/test-signatures.sh internet`: the job of the local stack asks the real servers of ClamAV once. Its set finds the test marker, and the real `sigtool` finds two planted faults. Then `ci/docproc.sh signatures` scans with the same files in our image `docproc`: a changed bit, a changed date, another file under a permitted name and half a set are never clean. The cache keeps the files for the next night, because the servers want that nobody loads a file twice | 3a |
| `result` | `ci/full-run-result.sh` writes `full-run.json`: full commit ID, all digests, result per area, tests that passed only the second time. `ci/gate.sh` makes the run red when an area is not green | 2a |
| `alarm` | `if: always()`, only on `master`. `ci/full-run-alarm.sh` opens or updates one issue "Full run is red" with the areas and the first red commit. After a green night it writes "green again"; a person closes the issue | 2a |

- One area is one job. A red area never hides another.
- `ci/test-full-run.sh` tests the choice of the commit and the result in `static`. `ci/test-browser-frame.sh` tests the repeat.
- **The issue "Full run is red".** At most one is open. Each later red run adds a comment and keeps the first red commit; the first green run after it adds one comment. Red after "green again" uses the open issue and has a new first red commit. A person can start a run for a typed commit: when it is red it counts, when it is green it changes nothing, because it says nothing about the newest commit. A typed text that gives no commit is no alarm. A run that is older than the newest one in a red issue changes nothing.
- The text has only the names of our jobs, their results, the numbers of the run and our own commit ID. The script knows the names of the areas and refuses each other one, so a new area also goes into its list. `ci/test-full-run-alarm.sh` compares this list with `nightly.yml` and opens no real issue.

`full-run.json` is a workflow artifact with the name `full-run` (90 days, T). A result is a word of GitHub: `success`, `failure`, `cancelled` or `skipped`. `unstable` is `null` when the browser tests did not end.

```json
{
  "fullRunVersion": 1,
  "commit": "<64 hex characters>",
  "run": 0,
  "attempt": 1,
  "images": null,
  "areas": { "browser-full": "failure", "stack-full": "success", "image-rescan": "success", "signatures": "success" },
  "unstable": [{ "file": "start/startPage.spec.ts", "title": "<title of the test>" }]
}
```

- The real start of a GitHub schedule can be hours late (measured: planned 03:17, median 12:44 UTC). This is a known limit of GitHub. On 27.12.2026 the full run started 6 h 34 min late, and `ci.yml` and `images.yml` 6 h 46 min. So no rule depends on the time. A red full run still has an owner on the day of its result. A release never waits for the clock: a person starts the full run by hand.
- A CRITICAL finding of `image-rescan` with a fixed version starts `bases.yml` by hand on the same day.

### 4.7 `watch.yml`

A workflow that never starts cannot report that it is broken. So a second one looks at it, daily:

1. Each scheduled workflow was started by its schedule in the last 48 hours (weekly ones: 8 days), and is not switched off. A new or changed schedule has the same time for its first start, from the day on which it reached `master`. GitHub can delay, drop or switch off a schedule. The list comes from the files. Only daily and weekly schedules are permitted; with another one the check stops. A workflow with a daily **and** a weekly schedule is a fault: GitHub does not say which line started a run, so a missing or red weekly run would hide behind the daily ones. Such work gets two files.
2. No workflow failed at its start three times in a row on `master`. Such a run has the result `startup_failure`, or it is red and has no job.
3. The cache of the repository is below 7 GB (T); the GitHub limit is 10 GB.
4. No quarantine entry (7.7) or exception of 09, section 6 ends in the next 3 days. Without this warning, the day after the end date stops **every** pull request, also an urgent repair.
5. The last scheduled run of each workflow is green. Each other end is a fault, also a cancelled run. A run by a push or by hand does not count, and a run without an end does not hide a red one. After a repair the fault ends when the red run is started again and is green, or with the next scheduled run.
6. `master` has a cache of Gradle (4.10). `java-fast` stays green when it cannot save one, because a fault of the cache service must not stop `master`. Without the cache each job with Java needs 1 to 4 minutes more.

An issue text holds only names of our workflows, numbers, days and our own commit IDs, and for check 4 the file, ID and place of the entry from our own files. Never a branch name, a title or a user name: strangers can choose these texts.

`ci/watch.sh` runs the checks, and `ci/watch-issue.sh` opens or updates one issue, "Pipeline watch". Each day it writes the new state there, with a comment when the faults changed. When a red workflow is green again, the comment says so. An issue of a stranger with the same title is not used. When no fault is left, the issue says so, and a person closes it. The run stays green after a fault, and is red when a check could not run.

The weekly report of section 14 has its own workflow, `pipeline-numbers.yml`. So this check sees when the report did not start or is red.

### 4.8 `codeql.yml`

Java, TypeScript and Python, once a night if `master` changed, not on pull requests and not on each merge: the Java job needs 5 to 7 min (measured in the model project), and it would take places from the build of the candidate. It is no gate and has no gate job, because it stops when the repository becomes private. Semgrep, Error Prone, ESLint and Ruff are the gates.

The job `plan` runs `ci/codeql-plan.sh`: it asks GitHub for the visibility of the repository and for the results of this commit. A language without a result gets a job `analyze`. So an unchanged `master` gives no work, and a night that failed is repeated. TypeScript and Python join when their first file is in Git. Java is compiled without the build cache, because CodeQL sees only what the compiler reads.

### 4.9 Dependabot

- One entry per ecosystem, with max 3 open pull requests (T), an own weekday and a waiting time of 7 days. GitHub applies the limit and the waiting time only to new versions, not to repairs of a security fault. So each entry has two groups that take everything, one for each kind, and an ecosystem has one open pull request of each kind. One library has two groups of its own before them: `qr`, which sees the recovery key. Each new version of it waits until an independent reader has read its whole code (08, section 5), and the other npm updates do not wait with it.
- Weekdays: Gradle Monday, GitHub Actions Tuesday, npm Wednesday, pip Thursday, Docker Friday. An entry comes with its first folder. T-ARC-18 checks this list.
- One thing is left out: `io.quarkus*` from 3.41 on, because Quarkus stays on the long support line (part 09, section 3.2). GitHub applies this also to repairs of a security fault. When a repair exists only in a newer line, no pull request comes; `ci/dependency-scan.sh` finds the fault. T-ARC-18 fails when this entry is missing or wider, or when another ecosystem leaves something out.
- For Python, Dependabot finds only names that end with `.txt` or `.in` (read in its source, 24.12.2026). So the packages of `docproc`, `docproc/dev` and `tools/test-files` are in `requirements.txt`.
- No automatic merge and no workflow with more rights for a bot.
- A bot pull request skips the changelog **gate**, not the validation. The check reads the author of the pull request, not the person who started the run. After the merge, the run on `master` reads the author of the squash commit, which GitHub takes from the pull request.

### 4.10 Caches

| Cache | Content | Written by | Size (T) |
|---|---|---|---|
| Gradle | Dependencies and build cache. `actions/cache` in `.github/actions/setup-java`. The cache of `setup-gradle` is off: it saves after a red job too, and its faster one is only a free preview for private repositories. The job that writes takes only a cache with the same build files, else it starts empty. Each other job takes the newest one of `master` then, and Gradle loads only what is missing. `java-fast` also loads the libraries of the tests of `build-logic` before it saves, because `java-build` saves nothing. **Only a green `java-fast` saves:** the cache of a red one had 135 MB and not 591 MB, and all later jobs took it because it was the newest | `master` only | 0.5 GB |
| npm | Download cache | `master` only | 0.2 GB |
| Virus signatures | The three files of ClamAV, about 113 MB, and the file in which `freshclam` remembers how long to wait. Written only by the full run | `nightly.yml` | 0.1 GB for each night, GitHub deletes them after 7 days |
| List of the pictures | Name and SHA-256 of each picture of the browser set, for section 7.8. Only a pull request restores it | `images.yml` on `master` | 15 KB for each run |
| Scanner database | **Not cached.** To restore it takes as long as to load it (section 1) | - | - |
| Test browsers | **Not cached.** Only the headless shell of Chromium is loaded on a pull request, and for the self-tests of the job `ui` also the full Chromium. Only the full run loads Firefox and WebKit, and their packages of Ubuntu. Playwright checks no hash of a browser, so `ci/tools.lock` has one, and `ci/browser-folder.sh` loads the file. A new Playwright version needs a new row there | - | - |
| Layers of the light images | **Not cached** | - | - |
| Layers of the base images | Registry cache, only in `bases.yml` | `bases.yml` | - |

A pull request from a fork can read caches of `master` (GitHub rule). So no secret and no private file may be in a cache or a build layer.

**A job that publishes or decides about a release restores no cache of GitHub.** These are `build` in `images.yml` on `master`, `bases.yml`, `first-push.yml`, `release.yml` and the full run in `nightly.yml`, and each job that can publish or sign. T-ARC-48 checks each step, also inside of our own setup actions, and refuses `type=gha` of Docker everywhere.

- **Why:** any job on `master` can write any cache of `master`, also a test job with many foreign libraries. A cache is an archive, and `actions/cache` unpacks it with the option `-P` of `tar`. So it can write a file at any place of the machine, before Gradle or npm compares a hash. To delete all but the libraries later is too late.
- **What we saw:** the option stands in the code of version 6.1.0, the one that we use. A trial by hand with `tar` and this option wrote a file outside of the folder; without the option `tar` refused it (27.12.2026). Nobody tried it on GitHub.
- **One exception, the virus signatures in the full run:** the servers of ClamAV want that nobody loads a file twice. A false archive could change the machine of the job `signatures` and make this one area green. It cannot reach another area of this run, because each has its own machine. But the changed machine could write a false cache for `master`, and `ci.yml` and `images.yml` could restore it. `sigtool` checks the files, but it does not help against a changed machine.
- **Not yet:** the runs of `ci.yml`, `images.yml` and `security.yml` on `master`. A release trusts them too, and the first two restore the caches. E35-07 decides which runs a release trusts.
- **Instead:** the job loads each library again. Gradle and npm compare it with the hash in Git. For Gradle with an empty home `ci/gradle-base-check.sh` shows it. For npm no test of ours shows it.
- **Cost:** the time of this build is not measured. On a pull request without a cache of Gradle it needed 151 and 158 s (4.3), with one 75 to 97 s in three logs of 27.12.2026. When a package server refuses, there is no candidate until a person starts it again. In the full run it makes an area red.

### 4.11 `official-samples.yml`

`ci/official-samples.sh load` loads the files of `testdata/official/SOURCES.md` from their offices and compares each SHA-256. The files are not in Git, so the run depends on servers that are not ours. It is no required check.

| Run | Loads |
|---|---|
| Pull request | Only the rows that are new or different from the list on `master`. It prints the name of each other row. It loads **all** rows when the script, the workflow or the columns of the list changed. When `master` is missing, the step stops and is red |
| Weekly, and by hand | All rows |

- A wrong hash is red in each run that loads the row. One fault does not hide the others: each row is loaded and named.
- **A server without an answer** has its own words: "no answer from the server" and not "different SHA-256". In a pull request that did not change the row of the file, this is only a warning in the summary, with the name of the file. It is red for a new or changed row, and in each run without a pull request. It is also red when no server at all gives an answer, because then nothing was compared.
- **A server that never answers the machines of GitHub:** its row can have the mark `, by hand <date>` behind the address. Then the job does not ask this server, and the summary has the name of the file and the date. A person or an agent loads the file on a normal computer with `ci/official-samples.sh by-hand <folder> <file name>`. This command prints the mark only when the hash is right. The job is red when the date is older than 90 days (T), or when the hash or the address changed and the date did not. A date that is missing or in the future is red in each run. We do not work around the block of a server. Today only the file of Bern has the mark.
- No other row can be left out, and there is no list of exceptions.
- **What a pull request does not see:** an office changed a file, and its row stayed the same. Only the weekly run finds this, up to 7 days later.
- `watch.yml` opens or updates its issue when the weekly run did not start or is red (section 4.7), up to a day later.

### 4.12 `first-push.yml`

One image with one `TEST-` file and no foreign part, `ghcr.io/artyomsv/docvault/test-push`, shows that the token, the link to this repository and a read without a login work (9.6). A person starts it by hand on `master`. The job `build` pushes only when the owner has set the repository variable `FIRST_PUSH_PERMITTED` to `yes`; `ci/first-push.sh` checks the same again. Before the login it looks into the image with `ci/push-check.sh`. **The image counts as public at the moment of the push, and nobody can make it private again.** GitHub says that a package takes the visibility of the repository when a workflow makes it with its token ([page](https://docs.github.com/en/packages/managing-github-packages-using-github-actions-workflows/publishing-and-installing-a-package-with-github-actions)). Another page says that a new package is private at first ([page](https://docs.github.com/en/packages/learn-github-packages/configuring-a-packages-access-control-and-visibility)). So the word of the owner is the only gate, and no step counts on a private time. A second start with the digest reads the image without a login. E35-06 deletes this workflow.

This stops a mistake and not an attack: who can push a branch to this repository can also write a workflow with `packages: write` there. A pull request from a fork has only a token to read.

### 4.13 `foreign-scan.yml`

Each week it looks for known faults in the images of other makers (09, section 6). The job `scan` loads the images by digest and starts `ci/image-scan.sh foreign`. It can only read. The job `issue` gets the findings as one line of JSON and starts `ci/watch-issue.sh --foreign-images`. It opens or updates one issue, "Faults in foreign images", with CRITICAL first. A comment comes only when the findings changed, and a person closes the issue. It runs only on `master`, so a try on a branch writes nothing.

No pull request waits for this scan, and a finding is not red. A release scans again and stops at a CRITICAL one (section 10.2). When the run is red or does not start, `watch.yml` says it (section 4.7).

---

## 5. Required checks and branch rules

`master` is the only long-lived branch (D19). Two modes:

| | Mode A: direct commits | Mode B: pull requests |
|---|---|---|
| When | Now, while the repository holds documents, design and the pipeline itself | From the first commit with product code (slice CD12) |
| Who writes to `master` | The owner | Nobody directly. Squash merge of a pull request |
| Checks | Run **after** the push. They cannot block it | `ci gate`, `security gate`, `images gate`, `cluster gate` must be green |
| Local hook (09, section 4) | required by agreement: secret scan, file guard, changelog validation | same |
| Red `master` | The next commit repairs it. Nothing else is pushed before | same; the repair has priority |
| Changelog gate | Compares the push: `before` to `after`. A `before` of only zeros means "check all files" | Compares base and head. After the merge also as in mode A |
| Release | not possible | possible |

The proof of the SHA-256 tool chain (CD01) uses a real pull request already in mode A.

Rules on GitHub, set by hand by the owner, and checked by `ci/repo-settings-check.sh A` or `B`, for the mode. The exact values are in `ci/repo-settings.expected`; this table and that file change together. The required checks come from the workflows that run on pull requests. A workflow with a path filter on `pull_request` gives none, because a required check that does not start blocks each other pull request. The script prints it with the word `skip`. Today this is only `official-samples.yml` (section 4.11); T-ARC-27 refuses a path filter in each other workflow. An environment may be missing until its workflow exists. A setting that cannot be read is a fault. The owner runs this script on his machine, because reading the settings needs a strong token, and such a token never goes into a workflow:

| Rule | Mode A | Mode B |
|---|---|---|
| No force push, no deletion of `master` | yes | yes |
| Straight history | yes | yes |
| Pull request needed | no | yes |
| Required approvals | - | **0**. There is one owner, and GitHub does not let an author approve an own pull request. The review of 10, section 20 is done by a second pair of eyes and written down in the pull request |
| All review threads answered | - | yes |
| Branch must be up to date before the merge | - | no. `master` tests each merge; this saves one more run per pull request |
| Bypass | - | nobody. In an emergency the owner changes the rule by hand; GitHub keeps a record |
| Tags `v*` | Only the owner makes them. Nobody moves or deletes them | same |
| Pull requests | Only from people with access to the repository ("Collaborators only"). This agrees with the rule "no outside contributions". Dependabot still opens pull requests then (seen on 24.12.2026) | same |
| Runs of outside people | Need an approval, for **all** outside people. The GitHub default asks only for the first one | same |
| Foreign actions | Only those of `actions`, `github` and `gradle/actions`, and GitHub refuses one without a full commit ID | same |
| Default token | read only; it cannot approve a pull request | same |
| Environments | As in section 3, without a bypass for administrators | same |

**A pull request brings its own checks.** It can change a workflow or a script in `ci/`, and then its green gate proves only what the new version tests. So the job summary of `ci gate` lists each changed file in `.github/`, `ci/`, `arch/` and `quarantine.yaml` first, and the second reader (10, section 20) reads these files. With one owner no GitHub function can replace this.

**Order of priority on a red `master`:** repair, or revert within 1 hour (T). A revert is a normal pull request.

---

## 6. Day-one set, and what each build step adds

### 6.1 Before the first product code

| Wave | What exists | Slices |
|---|---|---|
| 0 Proof | Every tool ran once in this SHA-256 repository, or has a written second way | CD01 |
| 1 Rules | `security.yml`, `ci.yml` with `static`, `java-fast` (only `arch`) and the gate; changelog tool and gate; Dependabot; rules on GitHub; `watch.yml` | CD02 to CD09 |
| 2 Frame | The project `e2e` with its listeners, tested against small `TEST-` pages in a foreign nginx image. The pages hold planted faults, and the frame must find each one. These self-tests stay for ever | CD10, CD11 |

### 6.2 Walking skeleton: the first product code

The first product code is `vault-service` with only a health path and `/api/public-config`, and `web` with one start page. **No feature work (step 2b and later) starts before the skeleton went the whole way:** pull request, stack, browser test, merge, candidate, full run, release pull request, release dry run.

### 6.3 Growth

**A build step is not done before its part of the main path runs in the pull request set.** The main path test T-UIX-01 is one test that grows. From about step 3b it is cut into parts that get their start state through the API; the unbroken path then runs in the full run. The test is `e2e/tests/mainPath/mainPath.spec.ts`, and [e2e/README.md](../../e2e/README.md) says how a step adds its part and how the path is cut.

| Step | New in the pipeline | New in the browser set `@pr` |
|---|---|---|
| 2a | Everything of 6.1 and 6.2; `images.yml`, `bases.yml` with `base-jre` and `base-web`, `nightly.yml`, `release.yml` as a dry run | Start page in both languages; CSP, console, headers, axe; Keycloak shows its login form |
| 2b | Isolation test in `java-services`; database in the stack; migration rules of 11.6 | Login with second factor, logout; a user without the role is refused |
| 2c | Vault fixtures; Firefox and WebKit at night | First run, unlock with the vault code, recovery key, page is empty after the lock |
| 2d | Upload marker test in the stack | Upload, list, view, download with the same hash, delete |
| 2e | Break tests of the key change; `kill -9` at night | Replace the vault code; the old one opens nothing |
| 2f | Chart, and `cluster gate` that installs it on kind; restore test, update and way back at night; first release for the stage `test` | Export: another program opens it, and it has the file with the same hash. Delete the account. From here each test can clean up through the product |
| 3a | Sandbox tests in `cluster gate`; the other clusters at night; sandbox images; small virus signature set | One `SCAN` job; a file with the EICAR text is `BLOCKED` |
| 3b | `docproc-base`; size limit of the image; time numbers for OCR | One page with a text layer. Real OCR of one page only at night |
| 3c | Search numbers at night | Find a word, the hit is marked |
| 3d | Fake AI server in the stack | Consent, limit reached |
| 3e, 3f | - | Check a value with the keyboard; accept a split |
| 4a to 4d | `ai-quality.yml` | Import a source; ask and get an answer with a citation; a false quote is refused; checklist; one finding |
| 5a to 5c | T-UIX-01 is complete | Field, fill guide, frozen return |
| 6 | Signed images in the registry, checked by the cluster | - |

---

## 7. End-to-end tests

The cases are in part 10. This section fixes how they run.

### 7.1 Stack

- The same `deploy/local/compose.yml` as for developers, with a small overlay `deploy/local/compose.e2e.yml`: own project name `docvault-e2e`, health checks every 1 to 2 s while a service starts, and a check of the port of `web`. Short limits for the lock tests come with the lock, and the fake AI server and the small signature volume with their steps. No second full compose file.
- `ci/browser-set.sh <new folder>` does all of this, and with `--part` only one part of it (section 4.3). It compares the stack with and without the overlay, so the overlay cannot switch on something else. Before the tests it plants two faults in the image `web`, a page that does not start and an inline script, and `@pr` must be red. With `--part` it does not: there `ci/browser-set.sh --faults` runs in the job `component-page`.
- The production images. No switch for tests in the product.
- One fixture starts `vault-service` again with another environment, and puts it back at its end: `fixtures/exportService.ts` makes the parts of an export small. This is a setting that each operator has (README, L64), so this is no switch for tests. Its tests run alone (`@serial`). `ci/export-proof.sh` does the same with the stack in the job `component-page`, and does not put it back: nothing uses this stack after it.
- `docker compose up --wait`, then the tests. No fixed waiting time. After a start, the script waits until each network card has its address, because Chromium stops a load when an address changes.
- On a CI machine the stack is not stopped at the end. The machine is thrown away.
- The stack uses the local CA, and no test ignores a certificate fault. `ci/browser-tests.sh <ca.crt> ...` starts Playwright and gives the CA to the headless shell of Chromium (a certificate store in an own home folder, made with `certutil`) and to Node (`NODE_EXTRA_CA_CERTS`). `ci/test-browser-frame.sh` proves both, and that another CA is refused. With `E2E_BROWSER=chromium` it starts the full Chromium of `ci/tools.lock` in the same way, and the same script proves this too. Firefox gets the CA from a file with rules (`PLAYWRIGHT_FIREFOX_POLICIES_JSON`). WebKit reads only the list of the system, so its processes see a longer list in this place (`unshare --mount`, needs `sudo`), and the computer keeps its own. `ci/component-page.sh` proves in the full run that both accept our CA and refuse another one. When a run ends, `ci/browser-tests.sh` ends each process that the run left, because Playwright does not wait for them after its time limit. A failed clean-up is red and shows the exit code of the tests.

### 7.2 Project `e2e`

```text
e2e/
  playwright.config.ts     projects: pr, serial, serial-firefox, serial-webkit, full-chromium, full-firefox, full-webkit, stage
  playwright.repeat.config.ts  10 runs of new and changed tests, section 7.7
  target.ts                the only file with an address or a variable of the environment
  lint/                    own ESLint rules and their planted faults
  fixtures/                listeners, users, login, vault code, vault, documents, pictures beside the reference
  api/                     types generated from the OpenAPI file
  tests/<feature>/         one file per page or flow
  component-page/          the component page of ui and its pictures, own configuration, behind the image `web`. Also the unlock key, until a page makes it
  self-test/               TEST- pages with planted faults, their own configuration and nginx file
  quarantine.yaml          section 7.7, read by quarantine.ts
```

Rules, each checked by ESLint or `arch`:

1. Elements are found by role and name (`getByRole`), never by CSS. So a change of the layout breaks no test. A password field has no role, so `getByLabel` is permitted too.
2. `waitForTimeout` is forbidden.
3. The listeners for CSP violations, console output and requests to another origin are on for every test. They are in `fixtures/listeners.ts`, and each test takes its `test` from there. ESLint refuses the `test` of Playwright, a browser context that a test makes itself, a listener that is replaced or taken away, and `test.fail`. One exception: a test that wants a refusal of the service names its path and its status with `expectRefusal`, and this permits one line of the console. The self-tests plant a second line, another path and another status, and each is red. A second exception: `fixtures/knownLines.ts` has the lines of Firefox and WebKit that are no fault of the app, each only for its browser, with its reason and its exact text. Two of them are permitted only while `takePicture` makes a picture, so ESLint refuses each other way to make a picture in `tests/` and `fixtures/`. Chromium has no such line. A third exception, only in Firefox: it reports the first files of the login page while the tab still has the old address. `fixtures/loginWay.ts` permits them only from the start of the navigation to the login service until its end.
   - Console output is each line, and each error that nobody catches.
   - Another origin is each one except `E2E_BASE_URL`. The origin of `E2E_LOGIN_URL` is permitted for a navigation, and for requests of the login page itself. A WebSocket counts too. A service worker has no page, so its finding says "no page".
   - The test becomes red at its end, and its message names each finding with kind and path. The detail (text, blocked address, origin) is there only for the local stack.
4. The target comes only from `E2E_BASE_URL`, `E2E_LOGIN_URL` and `E2E_USER_SOURCE`. The only default is the local stack. An address needs `https`. `E2E_USER_SOURCE` is `local` (users are made in the Keycloak of the local stack) or `stage` (E33-13 decides how a stage gives its users). An empty variable or another value stops the run before the first test, and the message does not show the value. `ci/browser-tests.sh` adds `E2E_SECRETS_FOLDER`, the secrets folder of the stack that has this CA, and `E2E_RUN`, 8 random characters. Only tests with a user need them.
5. Data is prepared through the public API with the generated types, never with SQL. If the API changes, the compiler finds it.

**Self-tests of the listeners:** `ci/test-browser-frame.sh` serves `self-test/pages` with a foreign nginx image from `deploy/images.lock`. Each page has one planted fault, and its test must be red with exactly the named findings. A clean page and the way to the login must be green. Then the script switches listeners off in a copy, and the self-tests must see it. The certificates come from `deploy/local/init.sh`, so the pages have names of the local stack.

### 7.3 Users, vaults and limits

| Need | Fixture |
|---|---|
| User | New per worker; new per test when the test changes keys, sessions or the account. Name `TEST-e2e-<run>-<worker>-<n>`, made through the admin API of the test Keycloak with the client `docvault-accounts`, which can only manage users (09, section 11.1). Deleted when the worker ends |
| Second factor | One test sets it up through the page. All others use a known secret. **One login per user**: a one-time code works only once, so other tests load the stored login cookies. The first test of a worker logs in through the page. The cookies stay in the memory of the worker and are read again after each test, because the app can renew the login |
| Test of the first run, or of a replacement of the vault code or recovery key | Makes its own user and vault |
| Open vault | Made once per worker. The vault code and the recovery key stay in the memory of the worker; each test opens a new context and unlocks with the vault code. This is `openVault` of `fixtures/vaultUser.ts`. The vault has no document, and a test leaves it so. After a red test Playwright starts a new worker, and this one makes a new vault |
| End of each test | Locks the vault, also after a failure. Else limit L61 (8 open vaults) breaks the next tests. `ci/browser-set.sh --open-vaults` runs 12 red tests with a vault: each of them gets one, and when they keep their vaults, only 8 do. Each of these pages shows a new recovery key: the log and the reports hold none, and with the trace switched on the guard finds one. In the full run, and on a pull request when the fixture, this script or `OpenVaults.java` changes |

A test with a user takes its `test` from `fixtures/login.ts`. All secret values of a user (password, key of the second factor, codes, cookies) are also in the file `e2e/<name>` of the secrets folder of the stack. No artifact takes this folder, and the checks of section 7.8 search for each of its lines. The file must be new, so two workers never have the same user. The set shows that a new user has no role. That a user without a role is refused comes with the first path that needs one.

`ci/browser-set.sh --part` starts three workers, after a measurement of 02.01.2027: four machines with 4 cores ran the same tests on the same stack with 2, 3 and 4 workers ([run](https://github.com/artyomsv/scrivener/actions/runs/53280850212)). All were green.

| Workers | Part 1 | Part 2 | Busy cores of 4 | More than 3.6 cores busy |
|---|---|---|---|---|
| 2 | 161 and 175 s | 297 and 337 s | 1.8 to 2.4 | 1 to 5 % of the time |
| 3 | 112 and 133 s | 223 and 262 s | 2.3 to 3.1 | 8 to 35 % |
| 4 | 99 and 134 s | 203 and 241 s | 2.8 to 3.6 | 45 to 71 % |

With four there is no free core on a slow machine, and a test that gives the page 1 second can be red without a fault. The script writes the load of each run into its log. The full run keeps two workers, in its first step with all tests `@pr` on one machine and in the sets of the three browsers: both parts together, Firefox and WebKit are not measured with three, and this run is the proof for a release. `ci/browser-set.mjs workers` holds both numbers. The 10 runs of section 7.7 also keep two. So a test that is unstable only with three workers passes them and can be red later in another pull request. It is then an unstable test like each other one (section 7.7).

Tests that change a global setting or restart a service are in the projects `serial`, `serial-firefox` and `serial-webkit`.

### 7.4 Vault code

- The vault fixture reads the code from the page of the first run and types it into the form at each unlock. This is the same in Chromium, Firefox and WebKit.
- The code is made new in each run. It is never a fixed value in the repository, an environment variable or a file.
- A test with a code takes its `test` from `fixtures/vaultCode.ts`, and one with a login and a code from `fixtures/vaultUser.ts`: there the real service answers. It enters the code in one of three ways: at once like a password app, by paste, or by typing. Until P02 exists, the code comes from the form on the component page. A pull request does this in Chromium, and the full run also in Firefox and WebKit.
- The fixture gives the code to no test, so a test cannot print it. After each test it searches requests, address, title, history, storage, cookies, databases, cache, fields and global objects (`fixtures/codeSearch.ts`). A code that stayed makes the test red. The message names only the places. The search must first find the code in the field that shows it.
- A password app is not part of any run. The set checks the form (T-VCO-07); a person checks the filling (T-MAN-01).
- The test browser can ignore a certificate fault (section 7.1). A password app possibly does not. So this is a check by hand (spike 1, step 4).

### 7.5 Test data and fake services

Test data follows 10, section 3. Added here:

- **Fake AI:** one small server with TLS, module `fake-ai` (10, section 13). A word in the `TEST-` paper chooses the answer, for example `TEST-SCENARIO-FALSE-QUOTE`. An unknown word gives an error, not a friendly default. It counts requests. Whether the gateway may trust its certificate is OQ4.
- **Virus signatures:** a small file that knows only the EICAR text, so that no test needs the internet. The full set runs at night. Not verified. Such a loose file has no date, so `--fail-if-cvd-older-than` must not be used with it (04, section 20.4). It also has no `daily.cvd` with a date for the check of the program. How the test keeps the age check is open.

### 7.6 Which set runs when

| Moment | Set | Browser | Blocks | Budget (T) |
|---|---|---|---|---|
| Pull request, `master` | `@pr`: main path, one test per page, vault code, lock, axe for these states | Chromium headless shell | merge, candidate | 4:45 and 7:30 min for the two parts (4.3) |
| Full run | All: every axe state, 2 themes, 2 languages, 3 widths, long path | Chromium, Firefox, WebKit | release | 30 min |
| Stage `test`, after an update | `@stage`: only browser and public API | Chromium | the step to production | 5 min |
| Each stage, after an update | Smoke test (11.5), no login, no data | curl | the update is reported as failed | 30 s |

- On a pull request the browser set has two parts since 31.12.2026, each with its own build and its own stack. Section 4.3 says when a folder moves and when a third part comes.
- At the end of each part, `ci/browser-set.mjs time` writes into the summary of the job how long the tests and the whole part took, and a warning near the limit and above it (4.3). The 12 red tests of section 7.3 do not count, because they run only sometimes.
- Tags choose the set: `@pr`, `@serial`, `@stage`. `@no-repeat` belongs to section 7.7. A test with `@serial` runs only in the project `serial`, and in the full run also in `serial-firefox` and `serial-webkit`. Each of them is started alone. The full run has all other tests.
- A test with `@stage` uses no Docker, no SQL, no restart and no clock. The set refuses to start on a wrong version. Before step 2f, clean-up means a new namespace.
- The address and the results of a stage never appear in this repository.
- Accessibility runs inside the normal tests, with one helper. `bypassCSP` is forbidden, because T-UIX-02 would then prove nothing.
- Speed numbers of a shared machine are reported, never a gate. Counts are a gate: file sizes, requests per page, polls per interval.

### 7.7 Rules for unstable tests and red runs

1. Pull request and `master`: no automatic repeat. Full run: one repeat. A test that passes only the second time is reported as unstable, and the full run is still green. **Exception: tests of isolation, keys, lock and consent have no repeat anywhere**, because the full run is the proof for the release.
2. One issue per unstable test. It is repaired or removed within 7 days (T).
3. `quarantine.yaml` takes a test out for a time. An entry needs an issue (`owner/repo#N`), a reason and an end date, max 7 days (T) from now. After this date `java-fast` is red.

   ```yaml
   - file: tests/documents/TestSample.spec.ts
     title: the page shows the list
     issue: owner/repo#N
     reason: the list is sometimes empty
     until: 1970-01-01
   ```

   All five keys in this order; a file without an entry holds `[]`. `title` is the full title of one test, as it stands in the file, and stands there only once. T-ARC-36 checks each value. `quarantine.ts` takes the tests out of each project. In a test file `skip`, `fixme` and `retries` are forbidden by ESLint, so there is no second way without an end date.
4. **Tests of isolation, keys, lock and consent are never in quarantine.** An unstable one can be a real race in the product. They have the tag `@no-repeat`. T-ARC-36 reads whole files: a file with this tag has no entry in the quarantine, and a file that names a test of T-ISO, T-KEY, T-VCO, T-SES, T-UIX-03 or T-JOB-07 needs the tag. So keep these tests in own files. The full run starts tests with this tag without a repeat.
5. A new or changed browser test runs 10 times in its pull request, max 3 minutes (T) on each machine. `ci/repeat-browser-tests.sh` takes each new or changed file in `e2e/tests`, with all its tests. One red run, or a run over the time, is red. The job then keeps the reports, one file `repeat-reports-<number>` for each machine, after the same check as all others (section 7.8). It needs the running stack, so it runs in the job `browser-repeat` of `images.yml`, after `ci/browser-set.sh --start`. A changed fixture starts no such runs. Tests with the tag `@no-repeat` run 10 times here too. This is no contradiction: the tag forbids a second try that hides a red one. Here nothing is hidden, because each of the 10 runs must be green, and a real race shows itself sooner. **From two files or five tests on, two to five machines share the 10 runs:** one machine for each file, or for each 4 tests when this gives more, max 5 (T). So three files with one test each also start three machines. Each machine runs all these tests, with three machines 4, 3 and 3 times, with five machines 2 times each. So the work is nearly equal, and no test gets lost between two machines. The price: a fault that comes only from the third run on the same stack can stay hidden with five machines. `ci/repeat-browser-tests.sh --parts` gives the number. One red machine makes `images gate` red.
6. A red full run blocks the release of this commit (section 10.2). It does not block merges.
7. "Run again" on GitHub is also a repeat. The scripts read the number of the attempt; the report of section 14 counts it.
8. Why this is strict: 40 browser tests that each fail once in 200 runs give a red job in 18 of 100 runs (calculated). Then nobody believes a red job.

### 7.8 Reports

A Playwright trace holds page content, cookies and every typed text, also a vault code or a recovery key. And everybody with an account can download artifacts of a public repository.

| Place | Rule |
|---|---|
| CI with the throw-away stack | Trace and screenshot only after a failure (`retain-on-failure`), no video, kept 7 days. The component page and the comparison with the reference (10, section 14.3) also keep pictures of a green run. All users, keys and papers are made in this run and die with it |
| Stage `test` | Off. Only test name and result |
| Production | Never |

**A pull request uploads only the pictures of the pages that differ from `master`.** Each run of `images.yml` on `master` uploads all of them, and at the end of a green job `ci/picture-list.sh` keeps their names and hashes in a small list. On a pull request it deletes the pictures of each page that is equal to the newest list, and the summary of the job says how many, which run has them, and the name of each picture that is different, new or missing. A page is all pictures with the same number, for example `p02`, so dark and phone stay together. When one picture is new, missing or different, all of its page stay. Without a list, or when the list is broken or older than 5 days, all stay. Each part of the browser set has its own list. The list is in the cache of GitHub, so no job needs a new right. Only the job on `master` has a step that saves it. A pull request that changes the workflow could save its own list, but only its own runs would read it. `nightly.yml` and `release.yml` never read it (T-ARC-48). GitHub deletes a cache after 7 days without use, so "no list" is a normal case, and the summary says it. The list is data: each line must have the right form. It decides about no gate, and `ci/report-guard.sh` checks each file that stays. The night run of `images.yml` always uploads all. `nightly.yml` uploads its reports only after a red step. Known limit: when `master` changes a page and a pull request sets it back to the state of an older list, the page is left out until a newer list is there. Measured on 27.12.2026 with two runs of the same pages: 22 of 152 pictures stayed, with 2.0 MB and not 48.7 MB. They differ in each run, because they show a new name or a new order.

`ci/report-guard.sh` checks the folder before each upload, and also the content of each ZIP file in it:

| Rule | Value |
|---|---|
| File types | Only those that Playwright writes: `trace.zip`, pictures, `error-context.md`, `.last-run.json` also in a folder of the report, and in a trace its known folders. No link. The HTML report is not permitted: it holds many foreign addresses |
| Size | Folder max 80 MB (T), unpacked max 200 MB (T). Measured on 27.12.2026: 49 to 54 MB, nearly all of it the pictures in `pictures/`; the evening before it was 36 MB. Only the content of ZIP files counts as unpacked, and a green run has none. A trace of a red test had 0.6 MB, unpacked 0.8 MB |
| Secrets | No line of a file in the secrets folder of the stack. A secret with less than 8 characters stops the check. A line of 6 digits is a one-time code: it is searched only as a whole word in `error-context.md`, because the numbers of a trace can hold the same digits |
| Vault codes | No text with the form of a vault code or a recovery key: 9 groups of 4 characters with `-` between them (01, section 7.1), or only the first 8 groups, also without a sign between them, as on a sheet. These 8 groups are the whole secret. A find counts only with 8 or more different characters: the packed bytes of a picture with a large area of one colour can be a row like `DDDD` or `VJVJ`, and only one of about 10^14 real codes has fewer. No file holds such a code, so nothing else is known of it. A picture and single keys in a trace are not found |
| Addresses | Only `*.localhost`, also when the address is written in JSON or in a query. Three fixed texts are permitted, because they are in pages and scripts: `http://www.w3.org` (names of XML languages), `https://react.dev` (error texts of React) and the error page of Chromium |

**Tests with a login have no trace and no screenshot**, because these hold each cookie, typed text and the picture for the second factor. `ci/browser-set.sh` runs a red test with a login: its reports hold no secret, and with the trace switched on the guard finds one.

**Tests with a vault code have no trace, no screenshot and no video** for the same reason. A red `expect` of Playwright also stores the text of the page in `error-context.md`, with the text of each field. So the fixture replaces each code in the errors and their causes, and at the end it always leaves the page: it can show a code that the test has not read yet. It knows the codes of its test, so it also hides a piece with 8 characters or more, and a code with a colour, a line break or an HTML sign inside. Playwright puts a colour around the characters that differ, and the log drops it later: without this rule the log showed about 3 of 100 codes. The listeners replace a code in a line of the console. The form of a sheet is hidden also when the test does not know its code. `ci/component-page.sh` runs five red tests with a new code. One of them plants each of these ways, and one shows a sheet that nobody has read: the log and the reports hold no code (`ci/code-in-log.mjs` names the test, the length and the line of a find, but not the code), and with the trace switched on the guard finds one.

**Log of the job:** when `ci/browser-tests.sh` knows the secrets folder, it shows the output of Playwright only at the end and through `ci/hide-secrets.sh`. Each line with a secret of 6 characters or more is replaced, and the run is red.

`ci/report-guard.sh` prints the name of the file and the rule, never the value. It does not read the text inside a picture. A finding stops the upload, not the test result, and the upload runs only when the check was green. The check is also not green when it could not run. `ci/report-upload.sh` starts it and writes the size of the folder into the summary of the job, and without an upload the reason and a warning. When only the size stops the upload, it deletes the folder `pictures`, where also green tests write, and the guard checks the rest again. So the trace and the last picture of a red test still arrive. The upload leaves out hidden files. So a green run that is too big uploads nothing, and the summary says that only pictures were there. The full run always deletes `pictures`: three browsers write there, 182 MB on 27.12.2026, and each one writes over the files of the one before.

---

## 8. Changelog fragments

Taken from the model project (`tools/changelog`, copied by rule TD7) with changes. It starts on day one. It is also the change record for ISO control 8.32.

### 8.1 Folder and name

```text
changelog.d/
  README.md
  <type>-<slug>.md        one new file per change
CHANGELOG.md              written only by the release command
releases.json             written only by the release command
tools/changelog/          the tool and its tests: Node, no libraries
```

`<slug>`: starts with a letter or digit, then letters, digits, `.`, `_`, `-`. Two pull requests never change the same file, so they never conflict.

| Type | For | In `releases.json` |
|---|---|---|
| `added`, `changed`, `deprecated`, `removed`, `fixed`, `security` | What a user or operator can notice | yes |
| `internal` | A change that nobody notices, but that belongs in the record | no, only in `CHANGELOG.md` |
| `none` | Nothing to say | nowhere |

### 8.2 Format

```markdown
---
headline: The page shows when a file waits for the next unlock
upgrade: none
refs: owner/repo#0
---
- Before, the file had no mark in the list.
```

| Key | Rule |
|---|---|
| `headline` | Required for the six user types. One line, max 100 bytes, no control character. Says the result, not the technique |
| `upgrade` | Required for the six user types, permitted for `internal`. One or more of `none`, `config`, `migration`, `format`, with commas; `none` stands alone. An `internal` fragment without the key counts as `none` |
| `refs` | Optional. `owner/repo#N`, with commas. A bare number is refused |

| `upgrade` | Meaning |
|---|---|
| `none` | An operator does nothing |
| `config` | A new or changed required value or secret name |
| `migration` | A Flyway file |
| `format` | A new version of a locked record, a backup or a job message |

- An unknown or repeated key is an error.
- The body is a Markdown list without headings: a line starts with `- `, or it is indented and belongs to the point above. It is required when `upgrade` is not `none`: it says what the operator does.
- An `internal` fragment needs a body; its head is optional and holds only `upgrade` and `refs`. A `none` fragment has no head and holds one short reason: one line, max 100 bytes.
- Refused in head and body: a closing keyword before a reference (also with a colon or marks of Markdown between them), a bare `#N`, the working name of the product (D13), a value that the private data rules of 09, section 6 find. The tool reads the working name from the sentence in `README.md` that calls it so, because code must not hold it (T-ARC-14). A reference may hold it. When the final name is there, this rule goes away.
- Refused in the folder: a link, a sub-folder, an empty file, a file that is not UTF-8 or holds a control character, any other file.
- A message of the tool never holds the text of a fragment, only its file, line and rule: the log is public. Only `section` prints text, after the check.
- English only. If the app later shows release news to users, the format first gets a German headline, because all UI texts exist in both languages. This window is not part of the MVP plan.

### 8.3 Commands

| Command | Does |
|---|---|
| `new <type> <slug> <text>` | Writes a valid file and never changes one that exists. The text is the headline, the point of an `internal` fragment or the reason of a `none` fragment. It is required, because a sample text would be valid too and could reach a release. `upgrade` is `none` until the author changes it |
| `validate` | Checks every file in the folder and names every wrong one. Exit code 1: a file is wrong. 2: the check could not run, for example without `ci/secret-scan.sh`. `--staged` is for the local hook: it checks the staged files and not the folder, and leaves the private data rules to the secret scan of the hook |
| `gate --base <id> --head <id>` | Fails when a counted file changed and no fragment was **added**. A renamed fragment is not an added one. Exit code 2: an ID does not have 64 characters, or the commit is missing. `--author <name>` is the author of the pull request, for the exception of 4.9 |
| `next` | Prints the smallest permitted version |
| `release <version>` | Checks all, writes `CHANGELOG.md` and `releases.json`, deletes the fragments. If anything is wrong, it changes nothing. `--way-back <class> --reason <text>` stores a stricter class than CI calculates (11.6): `restore` or `forward-only`. The reason has the rules of a `none` fragment |
| `check-release <version>` | The version is the newest one, and `CHANGELOG.md` and `releases.json` agree: versions, dates, `upgrade`, way back, headlines and references. Names each late fragment with its `upgrade` (10.1); that is no fault |
| `section <version>` | Prints the text for the GitHub release. For the newest version the late fragments follow, under a heading of their own and with their `upgrade` |

Gate and release use the same code, so they can never disagree.

The fragments are gone after the release command. So `releases.json` keeps what `release.json` needs, newest version first:

```json
{
  "releases": [
    {
      "version": "0.0.1",
      "date": "1970-01-01",
      "upgrade": ["none"],
      "entries": [{ "type": "added", "headline": "TEST", "refs": ["owner/repo#0"] }]
    }
  ]
}
```

`upgrade` joins the values of **all** fragments, also of `internal` ones. `wayBack` and `wayBackReason` are there only if a person chose a class. `date` is the day of the release command in UTC.

`CHANGELOG.md` has one section per version, newest first: `## <version> - <date>`, then `upgrade`, then the fragments by type. The text of `none` fragments is in neither file. CI does not check the format of `releases.json`, because only the tool writes it.

### 8.4 Gate and exceptions

It is a step of the job `static`, so it is part of the required check `ci gate`.

**Not counted:** `docs/`, `design/`, `ci/`, `tools/`, `.github/`, `changelog.d/`, `CHANGELOG.md`, `releases.json`, `*.md` at the top level, `arch/`, `e2e/`, `stack-tests/`, `fake-ai/`, `testdata/`, `**/src/test/`, UI test files (`*.test.ts` and `*.test.tsx` in `ui/`). This list is in the tool, once.

**Counted**, because they change what runs: all product modules, `deploy/`, `gradle/libs.versions.toml`, `deploy/images.lock`, all lock files. **Everything that is not in the first list counts**, also a new folder and a deleted file.

The gate also compares the fragment with the change:

| Change in the pull request | The added fragments must have |
|---|---|
| File in `db/migration/` | `upgrade: migration`. If the file breaks older versions (11.6), the body also has the word "restore" |
| New required value in the values schema of the chart, or a new secret name | `upgrade: config` |
| New format sample in `testdata/formats/` | `upgrade: format` |

- The values schema is `deploy/helm/docvault/values.schema.json`. A value is required when a list `required` names it.
- The name of a secret is a name in the top list `secrets` of a compose file in `deploy/`, or the name after `/run/secrets/` in a counted file. It is new when no such place held it before. The secrets of the chart are values of its schema.
- A format sample is each new file in that folder that is not Markdown.

The only exceptions are a `none-<slug>.md` file, which a reviewer sees, and Dependabot (4.9). No label, no text in a commit message.

### 8.5 Version rules

- `X.Y.Z`, three numbers. `0.N.P` until the gate step.
- The next version is greater than the newest one in `releases.json`. It is used once.
- **N** grows with `added`, `changed`, `deprecated`, `removed`, or any `upgrade` that is not `none`. **P** grows with only `fixed`, `security`, `internal`. `release` refuses a smaller step than `next` prints. A person may choose a larger one.
- Before the first release the newest version counts as `0.0.0`. Without a fragment **P** grows, because the updates of Dependabot need a release too.
- There are no release branches. A repair is a normal change on `master` and a new release. Unfinished work is behind a flag (README 13.2).

---

## 9. Images

### 9.1 Decisions

| Topic | Decision | Why |
|---|---|---|
| Where Java and UI are compiled | Once on the runner, with a pinned JDK and Node. Thin Dockerfiles copy the output. No Gradle and no npm in a Dockerfile | No repeated downloads; one build for tests and images |
| Tool | One `docker buildx bake` call for all images in one job. The context is the checked-out folder, never a Git address | A release is one set; one start of a machine |
| Architecture | `linux/amd64`. No Dockerfile names it, so a second one stays possible | No target needs another one. If one comes: native runners, never emulation |
| Repeatable inputs | Bases by digest, libraries by hash, models by hash, JDK version | Needed for section 9.4 |
| Package update of the base system | Only in `bases.yml` | Fast builds; equal layers when nothing changed |
| Compression | gzip. No lazy loading of layers | A sandbox must not start before its image is complete |
| Labels | Title, full commit ID, licence, source. **No version** | The version is not known when the commit is built. It comes from `release.json` and the chart |
| Provenance and SBOM inside the build | Off. The scan job makes the SBOM | The digest holds no time |

`ci/build.sh` runs the same steps on a developer machine: outputs first, then bake. It stops when the JDK or Node is not the one of `ci/tools.lock`, and a second run without a change compiles nothing.

### 9.2 Base images

| Base | Content | Used by | From step |
|---|---|---|---|
| `base-jre` | Temurin 25 JRE, package update | `vault-service`, `sandbox-runner` | 2a |
| `base-web` | nginx, package update. The update does not change nginx: the foreign image takes it from nginx.org with a fixed number. A new nginx is a new row in `deploy/images.lock` | `web` | 2a |
| `base-ops` | PostgreSQL client, `rclone`, `age` | `ops-tools` | 2b |
| `base-jlink` | Small glibc image, own Java runtime | `gateway`, `agent` | 3a |
| `docproc-base` | System, Python packages, models, in three independent layers | `docproc` | 3b |

- Built weekly, on a change of their files, and on the same day after a CRITICAL finding with a fixed version. The system stage uses `--pull --no-cache`.
- New digests arrive as a pull request that changes `deploy/images.lock`. A pull request made with the normal workflow token starts no checks. So `bases.yml` only prints the new digests, and a person runs `ci/bases-pr.sh`, which opens the pull request. An app can do this later (OQ2).
- `docproc-base` has two layers now, the system with Python and the Python packages. `deploy/images/docproc-root.py` chooses their files (part 04, section 20.1). The models and the three independent layers come with E35-14.
- `docproc-base`: a system update must change less than 150 MB (T), so that a node does not load everything again. PyTorch for CPU only. Size limit of `docproc`: 1.2 GB compressed (T); the real size comes from spike 2.
- A change of a base and the first use of this change are two pull requests: between them, `master` still builds with the old digest of `deploy/images.lock`.
- Each base is also a bake target. For a pull request that changes a base, bake builds it in the same job from the foreign image.

### 9.3 Which commit needs a build

**No image input:** `docs/`, `design/`, `changelog.d/`, `CHANGELOG.md`, `releases.json`, `*.md` at the top level. All other paths are image inputs, also `e2e/`, the chart, `ci/`, `.github/`, and a Markdown file inside a module: it can be a prompt or a text that goes into a JAR file.

If a file of this list still gets into an image, a release would ship an image without its last change. So there are two guards:

- `.dockerignore` starts with `*` and permits names (09, section 7.2). It now permits the finished outputs and no path of the list above. T-ARC-29 compares this section, `ci/no-image-input`, `ci/build.sh`, `.dockerignore` and the `push` trigger of `images.yml`.
- `.dockerignore` does not see what Gradle and npm read, because they now run outside Docker. So in CI, `ci/build.sh` **deletes the paths of the list before it compiles**. A hidden use then breaks the build at once. The list is the file `ci/no-image-input`. Without the variable `CI` the script deletes nothing, and with uncommitted files it stops.

**This makes the release fast:** a release commit changes no image input. So the digests of the commit before it stay valid, and nothing is built or tested again.

**The candidate of a commit:** `ci/find-candidate.sh <commit>` goes back along `master` (first parent, full commit IDs) while a commit changes only "no image input" paths, max 100 commits (T). The first commit with an image input is the image commit. If it has no candidate, the script never takes an older one. It prints the image commit, the run and all digests, or one fixed code:

| Code | Exit code | Meaning |
|---|---|---|
| `no_candidate` | 1 | The image commit has no candidate, for example because GitHub dropped its waiting build |
| `build_runs` | 3 | A build that can make the candidate still runs. Also a start by hand, because nobody can see its commit before it ends |
| `run_cancelled`, `run_failed` | 1 | The build of the image commit was cancelled, or is red |
| `foreign_run` | 1 | Only a run that is no proof by rule 11 of section 3 has an artifact with this name |
| `artifact_too_old` | 1 | GitHub deleted the artifact, or its time is over |
| `wrong_attempt` | 1 | The candidate is of another attempt than the newest one of its run |
| `two_candidates` | 1 | Two green runs made a candidate of this commit. A person deletes one artifact |
| `wrong_commit`, `wrong_run` | 1 | `candidate.json` names another commit, or another run than the one that holds it |
| `candidate_changed` | 1 | The download has not the hash that GitHub names |
| `candidate_invalid` | 1 | It has not the form of section 4.4, a check has not passed, an image is missing or unknown, or the file is over 1 MiB (T) |
| `not_on_master` | 1 | The commit was never the newest one of `master` (rule 12 of section 3) |
| `no_image_commit` | 1 | 100 commits without an image input |
| `bad_commit_id` | 2 | Not one full commit ID with 64 characters |
| `history_incomplete` | 2 | The folder has not the whole history of `master` |
| `not_readable` | 2 | Git or GitHub gives no complete answer |

### 9.4 Only changed images

| Stage | Way |
|---|---|
| Day one | All images are built on each image input. Equal layers are neither pushed nor pulled again |
| Later (CD29) | The digest of the last candidate is used again when the **input hash** of an image is the same |

Input hash = SHA-256 over: all files of the module and of the modules that it depends on (the list comes from Gradle, never from a person), catalogue, lock files, `build-logic`, Dockerfile, base digest. It needs no build that repeats byte by byte. `candidate.json` names in `builtFrom` the commit that really built each image.

Why it matters: a release that changes only the UI then does not restart `vault-service`, and no open vault closes. The whole set is still tested together.

### 9.5 Scan, parts list, signature

| | Blocks the build | Blocks the candidate | Blocks the release |
|---|---|---|---|
| Image rules (user, shell, tools, options, labels) | yes | yes | - |
| Scan: HIGH or CRITICAL with a fixed version (09, section 6) | no | yes | yes, with the newest database |
| SBOM (CycloneDX) per image | no | yes | - |
| Signature | - | - | Only `release.json` is signed. It holds every digest |

- **One signature is enough until the gate step**, because the deployment checks this one file and then uses only its digests. Signatures on the images themselves come with the admission check of the cluster (09, section 23). Then `release.yml` signs all digests in parallel.
- **Tool: `ssh-keygen -Y sign`** with an own Ed25519 key and the purpose (namespace) `docvault-release`. A signature with the same key for another purpose is refused. Reasons against cosign: it is one more program to load on the side of the deployment, and by default it writes into a public log. `ssh-keygen` comes with OpenSSH, writes into no log, and can use a key in hardware (OQ10).
- No GitHub attestations: for a public repository they go into a public list for ever.

### 9.6 Registry and visibility (D16)

**Decided by the owner on 23.12.2026: public packages on `ghcr.io`, in the same way as code-spire.** The path is `ghcr.io/artyomsv/docvault/<image name>`. The host is one setting; a digest stays the same after a copy to another registry.

The repository is public, so the images show nothing that the code does not show. But a public image cannot be called back: other people can keep a copy, and GitHub says that a public package can never become private again. So the content is checked **before** the push.

1. The workflow token pushes, with `packages: write` only in the job `build` on `master` and in `bases.yml`. There is no machine account and no stored token. Each image has a source label that links it to this repository.
2. Before each push, `ci/push-check.sh` looks into every image: no secret, no private key, no `.env` file, no test document, no path of a developer machine, and only files that the image rules permit. A finding stops the job.
   - It reads each layer, so also a file that a later layer deletes. It opens JAR, ZIP, wheel, tar and gzip files, also inside of each other. It reads the variables, the labels, the history and the names of the files too. An archive that it cannot open (xz, zstd, bzip2, 7z, lz4, a ZIP with a password) is a finding.
   - The rules for secrets and private data are those of `ci/secret-scan.sh`. Of a program, only text of 8 or more readable characters is searched, also when each character has two bytes (UTF-16). A list of users may have only `*` or `!` as the password.
   - `ci/push-check.rows` lists the files that each image may have. A row permits only that the file is there; its content is searched too. There is one exception: the path of the home of a person is no finding in a file of somebody else, because the programmer of a library can have a home. The files that our build makes have a row that calls them ours, also the Python environment and the German locale. There the path of a person is a finding. A file that our build puts into a wide folder of somebody else, for example `usr/local/bin`, is not seen as ours. A file of a package of Alpine, Debian or Python needs no row when its content is the one of the package. The same list names the known texts in foreign files, each with its rule, its package, its path, its content and its reason. The content is the word `package` when the package has a list with the hash of the file, and else the SHA-256 of the file; for a file in a JAR it is the one of the inner file. So a secret that a later step writes into a known file is red. A new hash after a new version is a wanted moment to look. For a JAR, a Python package and a foreign image the package has its version, so a new version asks again. A package of Alpine or Debian has only its name: each build takes the newest version, and a number would turn each pull request red on the day of an update. People would learn to ignore the check. Such a row permits only its rule in its exact file, and only when the content is the one of the package. After any other change of the file each finding in it is red, also the known one. For our own files there is no such exception. The settings have one: the fingerprint of the public key in the Python image, by the name of its variable and its exact length.
   - An empty search is a fault: an image without a layer or without a file, a layer with another hash than the image names, a file of the finished image that is in no layer that was read, and a search that does not find its planted value.
   - The log names the image, the layer, the file and the rule, never the value. The search looks at the name of each file too, also of an archive in an archive that nobody can open. A name with a secret is not printed.
   - It runs on each pull request with an image input, in the job `component-page` (4.3), and before the login in `ci/first-push.sh` (4.12). `build` (4.4) and `bases.yml` call it when they exist.
3. Everybody can download the images, so the licence of each foreign part in them must permit that: system packages, libraries, fonts, OCR and AI model files (NFR-63). A part without this permission is not in an image. Our own code keeps the label "All rights reserved". `ci/image-licences.sh` compares each package of the system in the parts lists with `ci/licences/system`. The answer of a row is `yes`, `source` (we must also give the source code) or `unclear`. The last two are findings, and an image with a finding is not pushed. At a merge they are only a warning. The parts list must also see each library: `ci/image-parts.sh` follows each one in `docproc` from its file to the package, the licence text and the parts list, and a gap is red at once.
4. The push is the last step of `build`. This is no full protection (3.1). The release key is never in a job that runs build tools.
5. Base images are public too. Pull requests, also from forks, pull them without a login.
6. Pushed images get the tag `sha-<12 characters>` for people. No script finds an image by a tag, and there is no `latest`.
7. **Released digests are never deleted** while a stage or a backup can still need them. Other digests older than 30 days (T) are removed by a person with `ci/registry-clean.sh`. It keeps every digest of a `release.json`, of a candidate that still exists, and of each version of `deploy/images.lock` in the last 90 days. Else the next pull request finds no base image.

**Local builds:** a person or an agent may build the images on the own machine when a local test needs them (`ci/build.sh` and bake). Such an image is never pushed and is never in a release.

---

## 10. Release

### 10.1 Steps

| Step | Who | What | Time (T) |
|---|---|---|---|
| 1 | Owner | `ci/release-pr.sh <version> --real` on the own machine: runs the changelog command, pushes `release/v<version>`, opens the pull request with the text of the section. It also starts `nightly.yml` for the newest candidate if this commit has no green full run. It stops if another `release/v*` branch is open, or if `master` has no candidate | 1 min |
| 2 | CI | Checks of the pull request. No image job, because nothing changed there | 3 min |
| 3 | Owner | Merges, and deletes the branch. This is the release commit | - |
| 4 | Owner | `ci/release-tag.sh <version> --real`: finds the commit that added the version, waits for `ci gate`, `security gate` and, until E35-06, `images gate` of this commit (max 30 min, T), then puts `v<version>` on it | 3 min |
| 5 | CI | Job `check` of `release.yml` | 100 s. The scan of the images of other makers needs most of it and runs beside the other checks |
| 6 | Owner | Approves the environment `release`. **This is the release button** | - |
| 7 | CI | Job `publish` | 60 s |

**Sum: about 9 minutes from the script to the published release, plus the clicks of the owner.** Steps 5 and 7 alone are the 3 minutes of section 2.2 (with the start of two machines). This is only true if the full run is already green; else add up to 45 min.

While the release pull request is open, merge nothing that is an image input. If it happens, the release has a new image commit, and that one first needs its own candidate and its own full run.

Both scripts need one of two words: `--dry-run` changes nothing, and `--real` makes the branch or the tag. Without a word, or with both, they refuse to run. They stop with a `gh` older than section 13 permits. They work on the newest `master` of GitHub, not on the files in the folder; also the check of the gates and its list come from there. They stop when `origin` is not this repository. An answer about the candidate or the full run that they do not know stops them. A text that is too long for a pull request (GitHub takes 65,536 characters) is cut, with a link to `CHANGELOG.md` on the branch. Nobody types a commit for the tag, so it cannot get to a later one. `ci/release-pr.sh` asks `ci/release-check.sh --full-run` for the candidate and its full run: these are checks 4 and 5 below, without a wait. The runbook is [release.md](../runbooks/release.md).

`ci/release-practice.sh` is the dry run for a person who does not want to type commands, on Windows with a double click on `ci/release-practice.cmd`. It gets the newest `master`, does the dry run of `ci/release-pr.sh`, waits for Enter and starts `release.yml` by hand, which is always a dry run. It takes no words, so it cannot start a real release.

A script on the machine of the owner needs no stored token in a public repository, and its pull request starts the checks, because a person opened it. A button in GitHub can come later with an app (OQ2).

If a pull request is merged while the release pull request is open, its change is in the release, but its fragment waits for the next one. `check-release` names such late fragments, and the release text shows them.

### 10.2 Job `check`

`ci/release-check.sh` fails with one fixed code per line. It builds nothing.

1. The tag has the form `v<version>`. Its commit is on `master`, and it is **the commit that added this version to `releases.json`**: its parent does not have it. A later commit also has the right `CHANGELOG.md`, but may hold a change that the changelog does not name.
2. `check-release <version>` passes for this commit.
3. `ci.yml`, `security.yml` and, until E35-06, `images.yml` are green for exactly this commit, by rule 11 of section 3. If they still run, the job waits.
4. `ci/find-candidate.sh` finds the image commit of the tag and its candidate (section 9.3). If the build still runs (`build_runs`), the job waits. All waiting together: max 15 min.
5. The image commit has a green full run, and `full-run.json` names the same commit and **the same digests** as `candidate.json`. If not: stop, with the command that starts one.
6. The digests exist. The parts lists of the candidate are scanned with the newest database, which may be 48 hours old (09, section 6), and have no blocking finding. Lists and not images, because the images would have to be loaded first (about 1 GB, T). Measured: 5 to 7 s for the database. `ci/test-image-scan.sh` shows for a test image with old parts that its list gives the same findings. CD22 compares both for the real images. The images of other makers that the stack or the chart of the tag starts are loaded and scanned (09, section 6): one open CRITICAL finding is a fault. This scan starts first and runs beside the other checks. It needed 77 s for the four images on 1.1.2027 ([run](https://github.com/artyomsv/scrivener/actions/runs/53079148710)). The list of scanned images must hold each one that `release.json` names in `foreignImages`. A scan that did not run, that has an old database or one without a date, that misses one of them or that wrote a line in an unknown form is no result: exit code 2, never "no fault".
7. The way back of 11.6 can be calculated and agrees with the entry in `releases.json`.
8. The version is greater than each published one.

| Code | Check |
|---|---|
| `tag_form`, `tag_not_on_master`, `tag_not_release_commit` | 1. It stops there, because no other answer means something then |
| `changelog_wrong` | 2 |
| `gate_not_green` | 3. Red, or missing after the wait |
| Each code of `ci/find-candidate.sh` with exit code 1, and `build_runs` after the wait | 4. Then 5 and 6 are not possible |
| `full_run_missing`, `full_run_other_digests` | 5. A full run with a skipped area does not count. It looks at the newest 50 green runs (T) |
| `digest_missing`, `parts_list_missing`, `finding_blocks` | 6. The digests are read without a login |
| `foreign_critical` | 6. A CRITICAL fault with a repaired version in an image of another maker, without an entry in `ci/exceptions/foreign-images.yaml`. A HIGH one stops nothing. The summary names each CRITICAL one in a line `look`. One without a repaired version is only such a line |
| `foreign_exception_bad` | 6. An entry in `ci/exceptions/foreign-images.yaml` is bad, too wide, has ended or is not needed any more. A line `look` names the entry |
| `release_json_refused` | 7. The writer takes the stricter one of the calculated class and the one in `releases.json` |
| `version_used`, `version_not_greater` | 8. A draft is not published |

The parts lists are the artifact `parts-lists-<image commit>` in the run of the candidate, one file `<image>.cdx.json` per image. The job `scan` of `images.yml` writes it from E35-06.

**Repair in a hurry:** the same way. A normal repair needs about 10 min on the pull request, 10 min to the candidate, 30 to 45 min for the full run (at the same time as the release pull request) and 5 min for the release. **Together about 70 min (T), of which the full run needs most.** There is no shorter way with fewer checks. If this is too slow for a live fault, the way back (11.6) is the faster tool. For a security fault that the older version has too, the deployment closes `web` until the repair is there.

A blocking finding in a system package needs a new base first: `bases.yml`, its pull request, then this way. About 90 min (T).

### 10.3 Job `publish`

0. Repeats checks 1, 5 and 8. The approval can come days later, and another release can be out by then. If job `check` is older than 24 hours (T), it stops, and the owner starts the run again.
1. Packs the chart with this version (`helm package --version --app-version`).
2. Writes `release.json` and signs it.
3. Makes a draft GitHub release, uploads the files, and then publishes it. So nobody ever reads half a release.
4. Checks the result with `ci/release-verify.sh`, as a reader would.

Files of the release: `release.json`, `release.json.sig`, `docvault-<version>.tgz`, one SBOM per image, `smoke.sh`. **No image file.** The text is the changelog section plus the late fragments, not the automatic list of GitHub.

A run by hand is always a dry run: it does job `check` and shows `release.json`. It makes the release commit of the next version in a copy on its machine, waits for nothing and prints each fault only as a note. A value that does not exist yet is zero. So it works before the first candidate. A known fault does not make it red, also not `foreign_critical`: this is a practice, and the note says what would stop the release. It is red only when `release.json` cannot be written, or when something cannot be read or scanned (exit code 2), because then it shows nothing about the real release. It cannot reach the key: the job `publish` starts only for the event `push` of a tag, and the environment permits only tags `v*`. The second rule alone is not enough, because a person can also start a run by hand on a tag.

T-ARC-28 reads `release.yml` and `ci/release-check.sh` and fails on `gradlew`, `npm`, `docker build`, `buildx` and `ci/build.sh`.

---

## 11. Hand-over to the deployment

> Releases are deployed from a separate private deployment repository. This repository never deploys and holds no credential for a running system.

### 11.1 Rights in each direction

| | This repository | Deployment repository |
|---|---|---|
| May read | Nothing of the other side | Our GitHub releases; our public packages by digest, without a login |
| May write | Own packages, own releases | Nothing here |
| Knows | Nothing: no address, host name, cluster, stage result or schedule | Our public key, stored in **its own** Git and changed only by a person |
| Starts | Nothing on the other side: no webhook, no dispatch, no pull request | Looks for a new release by schedule or by hand |
| Has | The private release key, behind the approval of the owner | Every secret of a running system |

- The deployment **never clones this repository**. It uses release files and digests only. (A tool that cannot read SHA-256 repositories is then no problem.)
- It keeps its own reviewed copy of `ci/release-verify.sh`. A script that comes with the release would check itself.
- A thief with the account of another person with write access gets no signed release without the approval. **A thief with a stored token of the owner can approve too** (3.1). Therefore the pick of OQ10: the signature needs a key in hardware.
- A thief with the release key gets a signed file, but still no deployment: a person approves there. This approval must not depend on the same stored token as the one here.
- **New release key** (planned, or after a leak): a person puts the new public key into the deployment. The old key stays there only for the versions that were released before the change, with their SHA-256, so that the way back still works. After a leak, each release since the possible leak is compared with its run.

### 11.2 `release.json`, version 1

All values are placeholders. The JSON schema is `deploy/release/release-v1.schema.json`. `tools/release/release-json.mjs` writes the file from the commit in the folder, `candidate.json` and the folder with the release files; nobody writes a value by hand.

```json
{
  "manifestVersion": 1,
  "product": "docvault",
  "version": "0.0.1",
  "commit": "<64 hex characters>",
  "imageCommit": "<64 hex characters>",
  "createdAt": "1970-01-01T00:00:00Z",
  "platform": "linux/amd64",
  "images": [
    {
      "name": "vault-service",
      "repository": "<registry>/<path>",
      "digest": "sha256:<64 hex>",
      "sbom": "vault-service.cdx.json"
    }
  ],
  "foreignImages": [
    { "name": "postgres", "repository": "<repository>", "digest": "sha256:<64 hex>" }
  ],
  "chart": { "file": "docvault-0.0.1.tgz", "version": "0.0.1", "sha256": "<64 hex>" },
  "files": [{ "name": "smoke.sh", "sha256": "<64 hex>" }],
  "database": {
    "schemaBefore": 0,
    "schemaAfter": 0,
    "oldestAppSchema": 0,
    "emptyDatabaseOnly": false
  },
  "formats": {
    "lockedRecords": [{ "type": "<record type>", "writes": 1, "reads": 1 }],
    "backup": { "writes": 1, "reads": 1 },
    "jobContract": { "writes": 1, "reads": 1 }
  },
  "packs": [{ "id": "ch-zh-tax", "version": "1970.0" }],
  "upgrade": {
    "from": "0.0.0",
    "kinds": ["none"],
    "wayBack": "previous-images",
    "newRequiredValues": [],
    "newRequiredSecrets": []
  },
  "proof": { "candidateRun": 0, "fullRun": 0 }
}
```

| Field | Rule |
|---|---|
| `manifestVersion` | A reader refuses a number that it does not know |
| `commit`, `imageCommit` | Full IDs. `imageCommit` is an ancestor of `commit` or equal |
| `images` | Exactly the list of README 3.3 that exists in this version |
| `images[].repository`, `foreignImages[].repository` | Only a public registry that the schema names (`docker.io`, `ghcr.io`, `quay.io`), so the address of a running system does not fit |
| `foreignImages` | The rows of `deploy/images.lock` that the local stack or the chart starts: tested together with this version. Not the bases and the tools of the checks. An image of a stack without a row is refused |
| `files` | Name and SHA-256 of every release file, except `release.json` and its signature |
| `database` | Calculated from the Flyway files of this and the last release. Nobody writes it by hand. `emptyDatabaseOnly` is `true` when an old migration was rewritten (permitted until the first real document, README 5). `oldestAppSchema` is the number that `ops.oldest_app_schema()` returns after the newest file (11.6, rule 3) |
| `formats` | Read from the code. `writes` and `reads` are the newest version that this release writes and can read; 0: there is no such format yet |
| `formats.lockedRecords` | One entry per record type, with the highest number of its samples `testdata/formats/<record type>/v<n>.bin`. The number counts per type (02, section 10), so one number for all types would hide a new version of one of them |
| `formats.backup` | The line `backup_format=<n>` in the script `deploy/ops/backup*` |
| `formats.jobContract` | The highest folder `contract/v<n>` of `job-contract` |
| `packs` | Read from the code: ID and version in the `PackInfo` of each module `pack-*`. Both are plain texts there. A pack has its own version of two or three numbers (07, section 3.3) |
| `upgrade.from` | Oldest version from which a direct update is tested |
| `upgrade.kinds` | From the entry in `releases.json`, joined with `upgrade` of the late fragments (10.1): their changes are in the images too |
| `upgrade.wayBack` | Section 11.6: `restore` if the last release is older than `oldestAppSchema`, if an old migration was rewritten, or if the last release cannot read a format that this one writes. **It is only true for an update from the release directly before.** For an older running version, `release-verify.sh` calculates it again |
| `newRequiredValues`, `newRequiredSecrets` | Names only, from the values schema of the chart: what it requires now and did not require in the last release. The values under `secrets` are names of secrets |
| `proof` | Numbers of the two runs. **0 is only in the output of a dry run**, where an input is missing; then its digests and hashes are zeros too |

**`ci/release-verify.sh <folder> <public key>`** checks the files of one release. The folder holds all of them and nothing else. The public key is a file with one line, `ssh-ed25519 <key>` or `sk-ssh-ed25519@openssh.com <key>`. The script is one file and needs only bash, jq, `ssh-keygen` and the core programs of Linux: no network, no Git, no clone. It holds the rules of the schema itself, and T-OPS-15 compares both.

It checks in this order and stops at the first fault: signature, form, files, version. Exit code 0: it prints `version <X.Y.Z>`. 1: it prints `refused <code>` to the error output. 2: wrong use, or a program is missing; that says nothing about the release.

| Code | Refused |
|---|---|
| `file_missing` | A file of the release is not there, or it is a link |
| `signature_not_valid` | A wrong key, another purpose, or a changed byte in `release.json` |
| `manifest_version_unknown` | `manifestVersion` is not 1 |
| `commit_not_full` | A commit ID that has not 64 characters |
| `image_not_by_digest` | An image with a tag, or without a full digest |
| `run_missing` | A run 0 in `proof`: the output of a dry run |
| `form_not_valid` | Each other form that the schema refuses, or two parts that do not agree: the chart and its hash in `files`, an SBOM that is not in `files`, a name twice |
| `file_unknown` | The folder holds a file that `release.json` does not name |
| `file_changed` | A changed byte in another file |
| `running_not_valid` | The file after `--running` has a wrong form |
| `version_not_newer` | The version is not greater than the running one, and `--way-back` is not there. So nobody can offer an old, signed, weak version |
| `version_not_older` | `--way-back` is there, but the version is not older. So a script that always gives this option does not turn the rule off |

**`--running <release.json of the running version>`** also prints `way_back <class>`: the class of the way back between these two versions. With `--way-back` the running version is the newer one of the two. The older version needs no restore only if its `schemaAfter` is not below the `oldestAppSchema` of the newer one, **and** it can read each format that the newer one writes, for each record type. Else the class is `restore`. It is never weaker than `upgrade.wayBack` of the newer version. Example: a stage jumps over one release. The new release alone changes nothing important, but the one between removed a column. Without this rule the stage would believe that it can go back without a restore.

Limit: a class that a person chose for a release between the two is not in either file, and also not that such a release rewrote an old migration (`emptyDatabaseOnly`). Who jumps over a release reads its text too.

### 11.3 What our side expects of a deployment

This is the contract for the chart, the scripts and runbook R10. The other side can use another tool, but not another order.

1. Verify `release.json`. Then the hashes of the files.
2. Check that the running version is not older than `upgrade.from`, that new required values and secret names exist, and that every digest can be pulled. Take the class of the way back from `release-verify.sh --running`, not from the field.
3. Render the chart with `release.json` as the value `release` (09, section 14.2). The rendered text is what gets applied.
4. The stage `test` gets the update first. Then the smoke test and the browser set `@stage`.
5. **A person approves production.** Production gets the same `release.json`, byte for byte.
6. No stage builds an image. No stage uses a tag.

| Approval | Who | Where |
|---|---|---|
| Release | Owner | Environment `release`, here |
| Update of `test` | The rules of the deployment repository; it may be automatic | there |
| Update of production | A person, after a green `test` | there |
| Way back | A person, with the older `release.json` | there |

### 11.4 Order of an update

`vault-service` runs as one instance (TD3), so an update has a short stop: about 1 to 2 minutes (T).

| Step | Action | If it fails |
|---|---|---|
| 1 | Load all new images on the nodes while the old version works. Sandbox images too, because each job starts a new container | Stop. Nothing changed |
| 2 | Runner to 0. Units end, or their jobs go back to the queue after the lease | Runner to 1, stop |
| 3 | If the class for this update is `restore`: close `web`, so that nothing is written after the backup | Open again, stop |
| 4 | Run the backup job and wait for its good end | Back to the start, stop. **No backup, no update** |
| 5 | Apply all except the runner. `Recreate` ends the old pod; the init container migrates; start-up checks run | The new version stays down. A person decides with the class of 11.6. **Nothing goes back by itself.** No script deletes a pod by force. After a failed migration the schema can stand between two versions: `ops.oldest_app_schema()` in the database decides if the older version may start |
| 6 | Smoke test | same |
| 7 | Runner to 1. It proves its network walls first | The app works, jobs wait |
| 8 | Keep a record: version, digests, backup name, schema before and after, duration, result | - |

- **No `helm upgrade --atomic`.** It would start the old version on the new schema.
- The chart puts the label `app.kubernetes.io/component` on each object, so that a staged apply is possible: `kubectl apply --selector 'app.kubernetes.io/component!=sandbox-runner'` is step 5, and the same with `=` is step 7. The three namespaces and their `default-deny` have the component `base`; before the first start they come first, then the Secrets.
- The chart can take a pull secret by name for each namespace that has pods. Our public images need none; a copy in another registry can.
- **The chart has no hook and nothing that goes back by itself.**
- The version is **not** a value of the pod template. It comes from a mounted file that the service reads again. So a release that does not change `vault-service` does not restart it. A running pod saw the new file after 82 s on kind (section 16).
- The file holds only the version `X.Y.Z` and at most one line end. Its path is `docvault.release.version-file`. The service reads max 64 bytes, and again when a question comes and the last reading is older than 10 s (T).
- Without the file the answer is the text `local`. A file with another form, or one that cannot be read, never changes the answer: the last good version stays, and the log gets `release_file_refused` with the code `release_file_not_valid` or `release_file_unreadable`. The smoke test then sees the wrong version.
- The build of the image sets `DOCVAULT_BUILD_COMMIT` to the full commit ID. The start log shows its first 12 characters.

### 11.5 Smoke test

`deploy/smoke.sh <app address> <login address> <expected version>`. Only bash (4.2 or newer) and curl (7.88 or newer), under 30 s (T) after the version is visible, no login, no data. It runs in CI against the test stack too, so it cannot become old. Both addresses are `https://<host>`, with a port if it is not 443, and without a path.

1. `/api/public-config` shows the expected version. Without this check the test can pass against the old version. It waits max 3 min (T); `DOCVAULT_SMOKE_WAIT` is another number of seconds.
2. `/` and one file with a hash answer 200 with the headers of 09, section 9.
3. `/api/me` answers as for a guest. A vault path without login is refused: 401, or 404 as long as the version has no such path.
4. `/internal`, `/job`, `/q` and `/ai` give 404.
5. The login redirect names exactly the app address, and the login page shows its form.
6. The certificates of the app and of the login are valid for 14 more days (T).

It stops at the first fault, and each kind has its own exit code:

| Code | Fault |
|---|---|
| 2 | Wrong arguments, or there is no curl |
| 10 | The app gives no answer, or its certificate is not trusted |
| 11 | The app does not show the expected version |
| 12 | The start page or its script is missing |
| 13 | A header of 09, section 9, is missing, wrong or there twice |
| 14 | `/api/me` does not answer as for a guest |
| 15 | A vault path is open without a login |
| 16 | An internal path is open |
| 17 | The login redirect names another login or another app |
| 18 | The login page has no form |
| 19 | A certificate ends in less than 14 days |
| 20 | No answer in the middle, or the checks needed more than 30 s |

- It prints no address and no part of an answer. It sends no cookie, no name and no password.
- curl follows no redirect. The script opens the login page itself, and only after the address in the redirect was the expected one.
- An own CA comes from `CURL_CA_BUNDLE`, as curl reads it. There is no switch that takes an untrusted certificate.
- `ci/test-smoke.sh` (T-OPS-17) plants a fault for each code against the running stack.

The version check proves the configuration, not the bytes. So the deployment also compares the digests of the running pods with `release.json`.

A smoke test with a login and a `TEST-` vault runs on the stage `test` only. In production it would need a stored password, a second factor and a vault code: a new target for a thief (OQ5).

### 11.6 Database changes and the way back

| Class (`wayBack`) | When | Way back | Data loss |
|---|---|---|---|
| `previous-images` | No migration, or only additions that the last version accepts | The older `release.json`, normal update | none |
| `restore` | A migration removes or changes something that the last version uses, or a new locked format is written | Restore (09, section 21) with the older `release.json` | Everything after the backup |
| `forward-only` | A restore would be worse than the fault, for example after days of use | Repair and release a new version | none |

CI calculates `previous-images` or `restore`. A person may only choose a stricter class. A chosen class comes from the release command, with a reason (8.3).

Rules for migrations, added to 02, section 15:

1. First add, then use, then remove, in **different releases**.
2. **`ci/migration-check.sh`** reads each Flyway file of the commit. It has a list of additions: a new schema, table or function; a new index that is not unique; a new column with a known type that may be empty or has a fixed default, also with a check of this column alone and without `IS`; rights; and each rule for a table of the same file, also its one row of default values. **Everything else gives the class `restore`**, also a statement that it does not know. So `DROP`, `RENAME`, a changed column type, `SET NOT NULL`, a new rule for the rows of an older table, and a reference to an older table without `ON DELETE CASCADE` or `SET NULL`: the older version does not know the new rows and could not delete the old ones. The body of the fragment must say "restore" (8.4).
3. **The schema check accepts a compatible newer schema.** The function `ops.oldest_app_schema()` gives the oldest schema number whose app still works (02, section 15). A migration that breaks older versions replaces this function in the same file and returns its own number, else `ci/migration-check.sh` is red. A build starts when its number is equal to the schema, or when the schema is newer and the build is not older than this function says. A build from before the function accepts only its own schema.
4. A migration never touches a locked value. A new locked format is written only one release after the version that can read it.
5. If a file fails, PostgreSQL undoes this file, but files before it stay. An index that was built `CONCURRENTLY` can stay broken; R10 has a step for it.
6. After a restore the delete list is applied before anybody logs in (09, section 21). Else deleted data comes back.
7. Each full run tests the update from the last release with data and an open session, and then the way back of its class. One more case has two `TEST-` migration files of which the second fails: the service stays down with a clear code, and the way back of the class works from this state.
8. The older version finds newer Flyway files in the database when it comes back. Its `migrate` must accept them and change nothing (the Flyway default; seen in `MigrateTest` with a planted row, not yet with a real older image).

---

## 12. When the repository becomes private

Facts from the GitHub documents, seen on 23.12.2026. Read them again before the change.

| Part | Change | Our answer |
|---|---|---|
| Runners | 2 CPU and 8 GB instead of 4 and 16; paid minutes after a free part | Budgets grow, about 1.6 times (T). Estimate: 40 runner minutes per merged change for the image part alone. A normal pull request of the model project uses 42 runner minutes, one with cluster tests 87 (measured). A full run each night could need more than 4,000 a month (T), which is more than the free part of the Free and Pro plans (about 2,000 and 3,000). So it runs only for a new candidate (4.6) |
| Own runner | Permitted only after the change (decisions.md 5.4). It can keep a cache on its disk, which is the fastest way | A separate machine without access to any running system. The label is one variable |
| Approval of the environment `release` | Required reviewers need a public repository on the Free, Pro and Team plans | **Before** the change: move the signing to the machine of the owner, with a key in hardware (`ci/release-sign.sh`). `release.yml` then ends with an unsigned draft. If OQ10 is answered with the pick, this is already done |
| **Environments and their secrets** | On the Free plan they stop: GitHub ignores the rules and the secrets of an environment as soon as the repository is private. The push of images does not need them | The key for signing is the only one that matters: see the row above |
| Rules for branches | Depend on the plan | `ci/merge-check.sh` reads the results before a merge |
| CodeQL, dependency review, GitHub secret scanning | Need a paid product | They are no gates here |
| Release files | Need a login to read | The deployment gets a token that reads the contents of this one repository |
| `setup-gradle` | Its faster cache is a free preview for private repositories | We use `actions/cache` (4.10) |
| **Images** | A public package can never become private again. All images from before the change stay public | **Before** the change the owner decides again: new private packages with new names and a pull secret, or public images as today |
| Artifacts and caches | Count against a storage limit | Short times; see 4.10 |

`ci/required-checks` names each required check with its workflow and its script. `ci/private-mode-check.sh` fails today if a required check exists only as a GitHub function: a gate that is not in this list, a job of such a workflow that starts no script in `ci/`, or a foreign action that does more than bring files and take reports away. `ci/merge-check.sh` reads the same list.

---

## 13. SHA-256 rules (D18)

GitHub offers SHA-256 repositories as a public preview since 03.12.2026, and it can change. The format of a repository cannot be changed later. So **CD01 runs before all other slices, and before the tickets are created on GitHub.** If checkout fails there, the owner goes back to SHA-1 while this costs nothing.

**If GitHub ends or breaks the preview later:** published releases and running systems are not affected, because they use digests and files, never Git. The way out is a new repository with a changed history; all commit IDs change. The `release.json` of that time gets `manifestVersion` 2 with the new length of the ID, so that no reader has to guess.

| Topic | Rule |
|---|---|
| `actions/checkout` | v6.0.3 or newer; also v7.0.1. v4.4.0, v5.1.0 and v6.0.2 cannot read the format |
| `github/codeql-action` | v4.36.0 or newer |
| `gh` on machines and in agent images | 2.107.0 or newer; older ones cannot fill a pull request from commits |
| Git in a container | 2.30 or newer |
| Pattern for a full ID | `^([0-9a-f]{40}\|[0-9a-f]{64})$`. Foreign actions still have 40. Our own commits: exactly 64 |
| "No commit" in an event | `^0+$`, never a fixed length |
| Short ID | 12 characters |
| Kubernetes | A label value has max 63 characters, so a full ID does not fit. Full ID as an annotation, 12 characters as a label |
| Image | The full ID fits into a label and a tag. The build gets the ID as an argument |
| JGit | Cannot read the repository. No Gradle plugin reads Git. Spotless: no `ratchetFrom`, `lineEndings = UNIX`. No Git data of `quarkus-info` |
| Docker build | From the checked-out folder, never from a Git address |
| Semgrep baseline, `osv-scanner`, Trivy on a folder, Spotless | Proven only in their source code. Second way: a plain file export with `git archive` |
| Submodules, subtrees | None. Git cannot fetch between the two formats |
| Reader of releases | Never clones this repository (11.1) |
| Review and build agents | An agent that clones with JGit, or expects 40 characters, does not work here |

---

## 14. Numbers that the pipeline keeps about itself

`ci/pipeline-report.mjs` reads the runs through the GitHub API. `pipeline-numbers.yml` runs it each Monday: a table in the job summary, one JSON file as an artifact (90 days), and one line in the issue "Pipeline report". It needs no secret and holds no name of a person, a branch or a title.

- **Week:** the 7 days (UTC) before the day of the report, and only ended runs of our own workflows.
- **Limit of calls:** GitHub needs one call for the jobs of one run and permits 1,000 calls in an hour (by its documents). The report makes max 300 (T). It reads all runs, but the jobs only of whole pull requests, chosen by a hash, until the limit. The summary says how many.
- **Wait** of a job: from the moment when the jobs before it are done until it has a runner. **Work:** the longest way through the `needs` of the workflow without any wait. For a commit, the slowest gate counts.
- The time to the last check comes from the first attempt. Before a repeat, a person thinks.
- **Red without a change:** a red run that a repeat of the same commit made green. The reason stands only in the log.
- **A number without data is a dash, never 0.** Without their data these rows are a dash: merge to candidate, commits without a candidate, release, steps of `images gate`, image sizes. **Full runs** counts only the nights of the week, because a start by hand must not hide a red night. The first two start with the job `candidate` in `images.yml` (E35-06). The pull request that brings the data of another one also adds its calculation.

| Number | Warning when (T) |
|---|---|
| Pull request: time to the last required check, p50 and p90, **with and without the queue** | p90 without the queue over 15 min |
| Wait for a runner, per job, p50 and p90 | p90 over 5 min |
| Merge to candidate, p50 and p90, with the queue | p50 over 12 min |
| Tag to published release, without the approval | over 5 min |
| Runs with an attempt above 1, per workflow | more than 5% in one workflow |
| Runner minutes per pull request; number of jobs per commit of a pull request | p50 over 14 jobs |
| Time of each step in `images gate` | over its budget for two weeks |
| Red runs without a change in the code: download, start of a container, unstable test | more than 5% |
| Full runs red in a row; age of the newest green one | 3 in a row |
| Tests in quarantine, and the first end date | any entry after its date |
| Cache size and use | over 7 GB |
| Compressed size of each image, and bytes that a node must load for an update | `docproc` over 1.2 GB; any image over 20% more than last week |
| Commits on `master` without a candidate | more than 1 in 5 |

A warning in two weeks in a row opens or updates one issue, "Pipeline warning". The week before is read from the issue "Pipeline report": when a person closes it, a new one starts and the first warning counts again. A budget is changed only in this file, with the measured numbers. Wait and work are always shown apart, because we can change only one of them.

---

## 15. Open decisions

| No. | Question for the owner | Pick | Until then |
|---|---|---|---|
| OQ1 | D16: where are the images? | **DECIDED 23.12.2026:** public packages on `ghcr.io`, like code-spire (9.6) | - |
| OQ2 | Release pull request: script on the machine of the owner, or a button in GitHub with an app? | Script | Script |
| OQ3 | May pull requests, and so perhaps forks, read the base images? | **DECIDED 23.12.2026:** yes, they are public (D16) | - |
| OQ4 | May the gateway accept one more CA certificate, set only by the operator and written into the start log? The fake AI server needs it with the production images | Yes, after a security review | Decision before step 3d |
| OQ5 | Is a smoke test without login enough for production until the gate step? | Yes | Yes |
| OQ6 | Does a red full run stop a release? | Yes | Yes |
| OQ7 | One network plugin on a pull request, the others at night? | Yes | Yes |
| OQ8 | Released system packages can be up to 7 days old, unless a finding starts a new base. Accepted? | Yes | Yes |
| OQ9 | Shall an agent that needs JGit review or build this repository from day one? | No. Else: go back to SHA-1 now | No |
| OQ10 | Where is the release key? (a) In the environment `release`, used after a click. (b) In a hardware key of the owner: `release.yml` ends with an unsigned draft, and `ci/release-sign.sh` checks, signs after a touch, and publishes | (b), from the first real release. A stolen token cannot sign, no key is on GitHub, and nothing changes when the repository becomes private. It costs one command and about 1 min (T). `ssh-keygen -Y sign` can use such a key; a second key in another place is needed | The text of this part, (a) |

---

## 16. Not verified

| Point | Closed by |
|---|---|
| All tools of section 13 in this repository | CD01 |
| Limit of jobs at the same time and cache limit for this account. GitHub documents 40 jobs for the Pro plan, which the account has since 24.12.2026, and 20 for the Free plan. Counted once after the change: 34. Measured on 24.12.2026, 15:38 to 17:40 UTC, from the times of 571 jobs of 114 runs: max 19 at the same time ([run](https://github.com/artyomsv/scrivener/actions/runs/51622098730)). Up to 43 jobs waited, and at that moment only 7 ran. So a job can also wait below the limit. The cache had 8.4 GB. On 02.01.2027, 06:17 UTC, 40 jobs of this repository ran at the same time, and never more in 4.5 hours. Open: the exact numbers and the reason for this wait, because other repositories of the account share the limit and were not measured | A week with more runs, section 14 |
| The browser set with three workers stays green for a week, and the jobs `browser-set` and `component-page` stay below 12 minutes in 10 runs in a row, also with a slow build (section 4.3) | The next 10 runs of `images.yml` with a changed product file, artyomsv/scrivener#1598 |
| The weekly report of `pipeline-numbers.yml` on GitHub: the token may read the runs, 300 calls fit into the time limit, and `github-actions[bot]` writes both issues. The self-test uses a small program instead of GitHub | First Monday after the merge, and the first warning in two weeks in a row |
| The weekly scan of the images of other makers on GitHub: the scanner sees the Go and Java parts in them, the time fits into 15 minutes, and `github-actions[bot]` opens the issue | First run after the merge |
| The workflow token can create and link each package without a step by hand. Two pages of GitHub do not agree if a new package of a workflow is public at once or private at first (section 4.12). We count on public at once | The first push (CD17) |
| Dependabot updates npm: its run of 24.12.2026 stopped at the time limit of 55 minutes. The last command, `npm install typescript@7.0.2 --force`, wrote nothing more after some seconds. The cause is not known ([run](https://github.com/artyomsv/scrivener/actions/runs/51644916537)) | Next run on a Wednesday |
| Dependabot offers patches of Quarkus 3.40. That it leaves out 4.0.2 for the BOM and the plugin was seen on 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51644914552)) | First patch of 3.40 after this day |
| The changelog gate skips the run on `master` after the merge of a pull request of Dependabot: GitHub names `dependabot[bot]` as the author of the squash commit. For the pull request itself this was seen on 24.12.2026 ([job](https://github.com/artyomsv/scrivener/actions/runs/51642725101/job/159629112037)) | First merge of a pull request of Dependabot |
| Gradle compares files from a restored cache with the hashes in Git. The jobs of `ci.yml` and `images.yml` still restore one | E35-07, which decides about these caches |
| A cache of GitHub writes a file outside of its folder on a machine of GitHub (section 4.10). Read in the code and tried by hand with `tar`, not on GitHub. The jobs of T-ARC-48 restore none, except the signatures. Open for `ci.yml` and `images.yml` on `master` | Not planned |
| Time of `build` on `master` without a cache of GitHub (section 4.4) | First run of the job, E35-06 |
| Nobody has started the dev mode of Quarkus since its web page (Dev UI) is left out of the libraries (`docvault.quarkus-service`). The build and the tests do not use it | First start of the dev mode by a person |
| A pull request with only documents ends `images gate` in less than 1 minute | First such pull request after the merge |
| Scan of the parts lists finds the same as the scan of the real images. For a test image it does (`ci/test-image-scan.sh`). For our three real images both had no finding on 26.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51890871909)), so this shows no difference and not much more. Since the scan knows Python and Java, `vault-service` has two findings ([run](https://github.com/artyomsv/scrivener/actions/runs/51954074446)). Open: a scan of its parts list that finds the same two | CD22 |
| `release.yml` with a real candidate, a real full run with digests, public images and a tag. The dry run works, 26.12.2026 (same run). GitHub accepts `queue: max`; that three tags in a row wait for each other was not seen | First candidate, first release |
| Five machines with 2 runs each need less than 180 s for about 40 browser tests (section 7.7). Three machines did share the 10 runs on 26.12.2026, and 22 tests were too many for them | First pull request with 17 or more changed browser tests |
| `ci/release-pr.sh --real` and `ci/release-tag.sh` with GitHub, and a dry release by a person with only the runbook. The owner made a dry release on 27.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52045617531)), but with a file for a double click and not with the runbook. This file is now `ci/release-practice.cmd`, with small changes. The self-test uses a folder and small programs instead of GitHub, and a small program instead of the hook. So the real secret scan and file guard have not seen a release commit | First dry run by the owner with the runbook, first release |
| Signature with a hardware key on the machine of the owner, and that `ci/release-verify.sh` accepts it | CD23 |
| One-time code only once, and making a second factor through the admin API of Keycloak | CD24 |
| `COPY --link` on a new base keeps our layers. With the builder of the Docker daemon it does not: each layer got a new ID, also with equal files, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51578566869)). Open: another builder, and fixed times in the layers | CD18 |
| Time until a mounted file with the version is visible in a running pod. On kind it was 82 s, measured once, 25.12.2026 ([job](https://github.com/artyomsv/scrivener/actions/runs/51789771146/job/160111874478)). `ci/test-cluster.sh` prints it in each run. Open: k3s | E36-10 |
| ClamAV with a very small signature file. An own signature works without the age option, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)). Open: a signature for the EICAR text, and the age check without a dated file | Step 3a |
| Size of `docproc`, and time to load it. The trial image with three OCR engines has 2,730,924,562 bytes, not compressed, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)). Open: the compressed size and the time | Spike 2 |
| GitHub rules and prices for a private repository | Before the change |
| `watch.yml` on GitHub: the token may read the runs and the cache, and `github-actions[bot]` opens and updates the issue. The self-tests use a small program instead of GitHub | First day after the merge, and the first fault |
| The local hook needs less than 2 s for a good fragment on Windows. A commit on a CI machine took 0.7 to 0.8 s, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51568652261)). On one Windows computer the secret scan alone took 3.1 s and the check of the fragments 0.7 s | A faster start of the secret scan |
| The weekly run of `security.yml` runs every scan | First Monday after the merge |
| The weekly run of `official-samples.yml` starts and loads all files but the one of Bern. This one was checked by hand on 26.12.2026 (section 4.11) | First Tuesday after the merge |
| `ci/push-check.sh` before a real push. It runs on pull requests; `build` and `bases.yml` do not exist yet. It does not see a secret that is packed in another way than its list of archives, or that is a picture. It also does not see a new file of somebody else in a folder that a wide row permits: `usr/local/bin/*`, `usr/local/lib/python3.*/**` and `opt/java/openjdk/**` in `ci/push-check.rows`. The content of such a file is searched, but not for the path of the home of a person | First push, E35-06 and CD19 |
| `ci.yml` and `images.yml` start at night and by hand with all jobs, and `watch.yml` reports a red night. The self-tests use a small program instead of GitHub, and a workflow can start by hand only when its trigger is on `master` | First night, and the first start by hand |
| All times and sizes with (T) | First 20 runs, section 14 |

---

## 17. Build slices

Each slice is one small pull request (mode A: one small set of commits). "Needs" names slices of this part (CD), of 09 (B) and of 10 (Q). "Replaces" names slices whose work moves here.

| No. | Slice | Needs | Acceptance check | Replaces |
|---|---|---|---|---|
| CD01 | Proof of the tool chain in the SHA-256 repository: one pull request, one workflow that is deleted at the end. Checkout first and alone, then Dependabot, gitleaks, Semgrep baseline, `osv-scanner`, Trivy on a folder, Spotless, CodeQL, bake, draft release | - | Each step has "works", "second way" or "stop" with a link to the run, in `docs/UNVERIFIED.md`. Checkout fails: stop, the owner decides | B01 |
| CD02 | Correct 09, 10 and README with this part, after the answers to section 15 | CD01 | No two parts say different things about a workflow, the release or the schema check | - |
| CD03 | Changelog tool, folder, README, tests | CD01 | Each refused case of 8.2 has a test; `new` writes a file that `validate` accepts | - |
| CD04 | `security.yml` with one job | CD01 and the scripts of B05 | Two planted faults of different scans are both named in one run; 0 scanned commits is red | workflow part of B05 |
| CD05 | `ci.yml` with `changes`, `static`, `java-fast` and `ci gate`; composite actions | B02, B03 | A red job, a cancelled job and a job that was skipped without an order each turn the gate red; an unknown path switches on all jobs | B04 |
| CD06 | Changelog gate in `static` | CD03, CD05 | Product code without a fragment is red; a `none-` file is green; a Flyway file without `migration` is red; Dependabot passes | - |
| CD07 | T-ARC-27: rules for workflow files (all jobs in the gate, the gate has no other `if`, permitted triggers, rights and environments as in section 3, cancel rule and `queue`, time limits, unique names of checks) | CD05, B03 | Each rule finds its planted fault | - |
| CD08 | Rules on GitHub for mode A, Dependabot groups and limits, `repo-settings-check` | CD05 | A force push and a moved tag are refused; max 3 open bot pull requests per ecosystem; an action without a full commit ID is refused; the script names each setting of section 5 that is weaker than written | - |
| CD09 | `watch.yml` and `pipeline-report.mjs` | CD05 | A schedule that did not run opens one issue, and the next day updates it; the report shows wait and work apart | - |
| CD10 | Project `e2e`: configuration, listeners, lint rules, self-test pages | CD05 | A planted inline script, a console line, a foreign request and a `waitForTimeout` are each found | part of Q06 |
| CD11 | Run the frame in CI with the headless shell and the local CA; `report-guard.sh` | CD10 | A planted secret stops the upload, not the result; reports live 7 days | - |
| CD12 | Mode B: required checks and pull requests | CD06 to CD08 | A direct push to `master` is refused; a red gate cannot be merged; a pull request with only documents is green in under 3 min | - |
| CD13 | Outputs once on the runner, thin Dockerfiles, bake file for `vault-service` (health path, `/api/public-config`) and `web` (start page), base targets | B02, CD12 | No Dockerfile runs Gradle or npm; the build works while Maven Central is blocked for Docker; one Java image takes under 20 s | build part of B06, B07 |
| CD14 | `images.yml` on a pull request: build, rules, stack, first browser test, times in the summary | CD11, CD13, B08 | A broken start page turns `images gate` red; no image is an artifact; p50 under 9:00 min over 10 runs, and the time of one run without a cache is written down | B13 |
| CD15 | `nightly.yml` with browser, stack, rescan, result and alarm; quarantine rules | CD14 | Two red nights give one issue with an update; a quarantine after its date is red; a red area does not hide a green one; a night without a new candidate runs only the rescan; a typed commit that is not on `master` is refused before the checkout | - |
| CD16 | `smoke.sh`, run in CI against the stack | CD14 | A wrong version, a missing header and an open internal path each fail; only bash and curl; under 30 s | - |
| CD17 | Public packages with the workflow token, `push-check.sh` | - | A read without login works for each package; an image with a planted `TEST-` secret or a `TEST-` private file stops the job before the push; a pull request cannot push | - |
| CD18 | `images.yml` on `master`: push by digest, scan and stack in parallel, `candidate.json` | CD14, CD17 | All later jobs use digests; a scan finding leaves no candidate; a red `ci gate` leaves none; the build restores no cache of GitHub; its time is measured, and then it gets an aim | - |
| CD19 | `bases.yml` with `base-jre` and `base-web` | CD13, CD17 | A planted old package fails the scan; new digests arrive as a pull request that starts the checks | - |
| CD20 | `find-candidate.sh`, and T-ARC-29: the list "no image input" against `.dockerignore` and the trigger | CD14 | With `TEST-` answers of the GitHub API: a release commit finds the digests of its parent; one changed product file finds none, also a Markdown file inside a module; a run of a fork with a branch `master`, and a job with the same name in another workflow, are no proof; the build works without the paths of the list | - |
| CD21 | `release.json` schema, writer and `release-verify.sh` | CD03 | Each refusal of 11.2 has a test; a jump over a release with a removed column gives `restore` | part of B19 |
| CD22 | `release.yml`, job `check`, as a dry run; T-ARC-28 | CD15, CD20, CD21 | A red gate, a missing full run, a full run with other digests, a tag outside `master`, a tag one commit after the release commit and a used version each give their code; the file has no build command; the scan of the lists and of the images find the same | part of B19 |
| CD23 | Release key, environment `release`, job `publish`, `release-pr.sh`, `release-tag.sh`, runbook "Make a release" | CD22 | A run from a branch cannot reach the key; no public log entry; digests in the release are those in the test log; three tags in a row are worked off one after the other, and a dry run cancels none; an approval after 24 hours is refused; tag to release under 3 min without the approval. The runbook has "new release key". With OQ10 (b): a release without the touch of the key is not possible | - |
| CD24 | Users, login with second factor and stored login in the browser frame | CD14, B10 | 20 runs in a row without a failure; two workers never use one user | - |
| CD25 | Vault fixtures with the vault code; Firefox and WebKit at night | CD24, part 01 | A new context unlocks with the code of the worker in all three browsers; a vault is locked after a failed test; 12 tests in a row do not reach L61 | Q06 |
| CD26 | `migration-check`, `ops.oldest_app_schema()`, new start-up check | B09 | A planted `DROP COLUMN` gives `restore`; the older build starts on an added column and refuses after a removed one | - |
| CD27 | Chart: digests only, optional pull secret, component labels, mounted version file, no automatic way back | B14 | One self-test per rule; a new version alone restarts no `vault-service` | - |
| CD28 | Update and way back on kind in the full run | CD21, CD26, CD27, B16 | Each class once, with data and a `DORMANT` session (T-OPS-06); a second migration file that fails leaves a state from which the way back works | part of B19 |
| CD29 | Input hash: use the digest of an unchanged image again | CD18, 20 green candidates | A change in `ui` gives a new digest only for `web`; a change in `vault-crypto` gives one for each image that uses it | - |
| CD30 | `cluster.yml` with one job on a pull request, other clusters at night | B17 | A pull request without a change there ends in under 1 min; a new plugin version really runs the tests again | - |
| CD31 | Browser set `@stage`, with addresses from the environment | CD25, step 2f | A test with Docker or SQL and the tag `@stage` fails `arch`; no user is left behind | - |
| CD32 | `base-jlink`, then `docproc-base` with independent layers | CD19, spike 2 | No shell in `gateway` and `agent`; a system update changes less than 150 MB; a wrong model hash stops the build | - |
| CD33 | Fake AI server and the extra CA | OQ4, part 04 | Each scenario word gives its answer, an unknown one an error; without the setting a local CA is refused | - |
| CD34 | Ready for private: signing outside GitHub, runner label, budgets | CD23 | A release works with `release.yml` that has no key; each required check runs as a plain script; the plan of the account keeps environments, or the push runs without them | - |

**Order:** CD01 alone. Then CD02 to CD12. CD13 to CD16 are the walking skeleton. CD17 to CD22 come next; CD23 waits for the answer to OQ10. CD01 to CD16 and CD20 to CD22 are done before step 2b starts.
