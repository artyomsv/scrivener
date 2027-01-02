# Specification 09: build, deploy, operate

Status: design phase, 23.12.2026. No code exists. The shared contracts are in [README.md](README.md). (T) marks a target or a proposal that nobody measured. "Not verified" marks a fact that nobody tested.

This part owns the repository layout, Gradle, CI, security scans, images, the local stack, the Helm chart, network rules outside the sandbox, the Keycloak realm, certificates, secrets, logs, metrics, alarms, backup, restore, updates and release. The tests themselves are in [10-testing-and-quality.md](10-testing-and-quality.md).

Contents: 1 Rules. 2 Repository. 3 Gradle. 4 Code style. 5 CI. 6 Security scans. 7 Images. 8 Certificates. 9 The `web` proxy. 10 Local stack. 11 Keycloak realm. 12 Configuration and secrets. 13 Start-up checks. 14 Helm chart. 15 Network rules. 16 Logs. 17 Metrics. 18 Operator data. 19 Alarms. 20 Backup. 21 Restore. 22 Update. 23 Release. 24 Runbooks and policies. 25 Reuse from code-spire. 26 Not verified. 27 Build slices.

---

## 1. Rules for this part

1. **Every check is a script with an exit code** in `ci/`. A workflow only calls the script. So a check still works when the repository is private, or on another CI system.
2. **The same images run in every stage** (NFR-60). Only configuration, secrets and the number of bundled services change.
3. **There is no mode without login, without TLS or without row-level security**, also not on a developer machine.
4. **Images are public packages on `ghcr.io`** (D16). Each image is checked for secrets and private files before the push (11, section 9.6). No image is a workflow artifact or a release file.
5. **A readable user file never reaches a disk, a log, an artifact or a backup.**
6. All pinned things have one home: versions in the catalogue, foreign images in `deploy/images.lock`, models in `docproc/models.lock`, programs that a check loads in `ci/tools.lock`.

---

## 2. Repository layout

```text
.
├── AGENTS.md                     rules for people and build agents, max 150 lines
├── CONTRIBUTING.md  LICENSE  NOTICE  README.md
├── CHANGELOG.md  releases.json    made at a release (part 11, section 8)
├── changelog.d/                  one file per change, joined at the release
├── settings.gradle.kts  build.gradle.kts  gradle.properties  gradlew  gradlew.bat
├── settings-gradle.lockfile  buildscript-gradle.lockfile
├── gradle/
│   ├── libs.versions.toml        the only place with Java versions
│   ├── verification-metadata.xml SHA-256 of every dependency
│   └── wrapper/
├── build-logic/                  convention plugins (included build)
├── vault-crypto/  job-contract/  text-index/
├── pack-api/  pack-ch-zh-tax/
├── vault-service/
├── sandbox-api/  sandbox-docker/  sandbox-k8s/  sandbox-runner/  sandbox-probe/
├── gateway/  agent/
├── docproc/                      Python; requirements.txt, dev/requirements.txt, models.lock
├── ui/  web/  e2e/               npm project, nginx image, Playwright
├── arch/  stack-tests/  fake-ai/
├── testdata/
│   ├── made/                     TEST- files made by our own script
│   ├── formats/                  one locked TEST- sample per format version (NFR-56)
│   ├── official/                 official samples with SOURCES.md (source, date, licence, hash)
│   └── quality/                  question sets E3 to E5 for the AI (part 06, section 18.1)
├── ci/                           one script per check
├── tools/                        small programs: the changelog tool, the writer of release.json, the script of the made test files
├── deploy/
│   ├── images/                   Dockerfiles, docker-bake.hcl
│   ├── images.lock               digests of all foreign images
│   ├── local/                    compose.yml, init script, .env.example
│   ├── keycloak/                 realm template, list of refused passwords
│   ├── postgres/                 01-roles.sh (part 02, section 2), pg_hba.conf
│   ├── helm/docvault/            chart
│   ├── ops/                      backup, restore, clean-up scripts
│   ├── signatures/               script and settings of the job that loads the virus signatures
│   ├── release/                  JSON schema of release.json (part 11, section 11.2)
│   └── alarms/                   Prometheus rules
├── docs/
│   ├── spec/                     this specification
│   ├── policies/                 short security policies (compliance.md 6.5)
│   ├── runbooks/                 section 24
│   └── UNVERIFIED.md             claims that no test proves yet
├── .gitattributes  .gitignore  .gitleaks.toml  .dockerignore
└── .github/                      workflows, composite actions, dependabot.yml, CODEOWNERS
```

- Modules are flat, with the names of README 3.1. Modules appear when a step needs them, not all on the first day.
- `arch` has this list of permitted top-level names (T-ARC-21). A new name fails until a person adds it here and there. This stops test output and private files from getting into Git by accident.
- Files `*.pdf`, `*.jpg`, `*.jpeg`, `*.png`, `*.heic`, `*.xml` with tax content are permitted only under `testdata/`. Pictures of the design are in `design/`. `ci/file-guard.sh` checks this and holds the list of permitted places.
- `CODEOWNERS` names the owner for `vault-crypto/`, `**/dao/`, `**/db/migration/`, `deploy/`, `.github/` and `ci/`.

### SHA-256 object IDs in Git (D18)

The commit ID has 64 characters, not 40. Consequences:

| Topic | Rule |
|---|---|
| Tools with an own Git library | They may not know SHA-256 repositories. Example: tools on JGit. Not verified. So no Gradle plugin reads Git, and Spotless does not use `ratchetFrom` |
| Version in the build | It comes in as `-PdocvaultVersion`, never from a Git plugin |
| Short commit ID | The first 12 characters. No script expects a length of 40 |
| Actions of other projects | Still pinned to the 40-character commit ID of *their* repository |
| `actions/checkout`, Dependabot, CodeQL, Semgrep baseline, gitleaks | Not verified with a SHA-256 repository. Slice B01 tests them first. If a tool fails, its check runs on a plain file export (`git archive`) |

---

## 3. Gradle

### 3.1 Settings

```kotlin
// settings.gradle.kts
pluginManagement { includeBuild("build-logic") }

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { mavenCentral() }
}

rootProject.name = "docvault"
include("vault-crypto", "job-contract", "arch")   // others when they start
```

```properties
# gradle.properties
org.gradle.parallel=true
org.gradle.caching=true
org.gradle.configuration-cache=true
org.gradle.jvmargs=-Xmx2g -XX:MaxMetaspaceSize=1g
systemProp.org.gradle.internal.repository.max.tentatives=6
```

- The last line gives each download six tries. `ci/gradle-base-check.sh retries` checks that Gradle still knows it.
- If the variable `MAVEN_CENTRAL_COPY` holds an address, both settings files ask it before Maven Central. Only CI sets it (part 11, section 3, rule 8). The hashes of the files stay the same.
- The configuration cache works with Quarkus 3.40, for `quarkusBuild` and for tests. `ci/gradle-base-check.sh quarkus-cache` checks it.
- The plugins `net.ltgt.errorprone`, `io.quarkus` and `kotlin-dsl` are not on Maven Central. The settings open the Gradle plugin portal only for their groups, and in the group `io.quarkus` only for the two modules `io.quarkus.gradle.plugin` and `gradle-application-plugin`. All other Quarkus parts are on Maven Central. All libraries of the modules come from Maven Central.
- `gradle-wrapper.properties` has `distributionSha256Sum`. `ci/wrapper-check.sh` compares the hash of `gradle-wrapper.jar` with a fixed value.
- Dependency verification: `gradle/verification-metadata.xml` with SHA-256. An unknown or changed file stops the build. Gradle reads only the file of the root build, so `build-logic` refuses to run alone: `./gradlew :build-logic:check`.
- Dependency locking in strict mode: every module and `build-logic` write `gradle.lockfile`, and the plugins of a build are in `buildscript-gradle.lockfile`. The dependency scan reads them (section 6). The formatters that Spotless loads are in no lock file; their version is in the catalogue and their hashes are in the verification file.
- A Dependabot update of a Java library changes the catalogue only. A person or build agent then takes the files that `ci/dependency-files.sh` writes with an empty Gradle home, looks at the difference, and commits it to the same pull request. CI runs the same command in the job `dependency-files`, fails when a file is different, and offers the new files as an artifact.

### 3.2 Version catalogue

```toml
[versions]
java = "25"
quarkus = "3.40.x"          # newest patch, check when the build starts
tink = "1.24.0"
lucene = "10.6.1"
langchain4j = "1.24.1"
aws-sdk = "2.61.4"
docker-java = "3.7.1"
junit = "6.1.3"
testcontainers = "2.0.5"
wiremock = "3.13.2"
jackson = "2.23.1"

[plugins]
quarkus = { id = "io.quarkus", version.ref = "quarkus" }
spotless = { id = "com.diffplug.spotless", version = "check" }
errorprone = { id = "net.ltgt.errorprone", version = "check" }
```

`check` is not a value for the real file. Test T-ARC-17 refuses a version that is not a fixed number, and a version in a Gradle file. It also looks at the npm and Python lock files, at `deploy/images.lock`, and at the foreign images in Dockerfiles and YAML files. `ci/calico.yaml` is a foreign file that nobody changes: each of its images must have its version and digest in `deploy/images.lock`.

**Quarkus stays on 3.40.** It is the newest line with long support: fixes [until 30.09.2027](https://quarkus.io/releases). Quarkus 4.0 has no long support and gets them only until 27.01.2027. So we take each patch of 3.40, and Dependabot offers no version from 3.41 on, for the BOM and the plugin (part 11, section 4.9). The move to a Quarkus 4 with long support is an own piece of work before the end date (section 22). It changes this text, the catalogue and the `ignore` entry together.

**Forced versions.** When Quarkus brings a library with a known security fault, `build-logic` forces a newer one. The list is in `docvault/gradle/Forced.kt`, and there is no other way to force a version:

```kotlin
val forcedVersions: List<Forced> = listOf(
    Forced("group:artifact", "0.0.0", reason = "advisory ID", since = "1970-01-01"),
)
```

Each entry has a reason and a date. T-ARC-17 fails when one of them is missing, and when an entry is older than 180 days (T): then a person checks if Quarkus already has a newer version, because an old force later keeps the version *down*. T-ARC-17 also fails when a library of the catalogue is in the lock files only with another version: the BOM of Quarkus and an old force win over the catalogue without a message.

The list is for the modules. A library that only the plugins of `build-logic` load gets its newer version from a constraint in `build-logic/build.gradle.kts`. A constraint never keeps a version down.

### 3.3 Convention plugins

| Plugin | Used by | Content |
|---|---|---|
| `docvault.java-base` | all Java modules | Toolchain 25, UTF-8, `-Xlint:all -Werror`, Error Prone, Spotless, locking, repeatable archives (no time stamps, fixed order) |
| `docvault.java-library` | `vault-crypto`, `job-contract`, `pack-api`, `pack-ch-zh-tax`, `text-index`, `sandbox-api`, `sandbox-docker`, `sandbox-k8s`, `fake-ai` | `java-library`, `api` and `implementation` kept apart |
| `docvault.java-program` | `gateway`, `agent`, `sandbox-probe` | `application`, `installDist`, fixed start options |
| `docvault.quarkus-service` | `vault-service`, `sandbox-runner` | Quarkus BOM, Quarkus plugin, no Dev Services for Keycloak, test profile |
| `docvault.test-tier` | all modules with tests | Tier of the module, JUnit, the annotation `@Covers` of `arch`, report path, `failOnNoDiscoveredTests` |

A module file then holds only its name, its tier and its dependencies:

```kotlin
plugins {
    id("docvault.java-library")
    id("docvault.test-tier")
}
testTier { fast() }
dependencies { api(libs.tink) }
```

If `-Werror` stops because of a warning in generated code or in a foreign annotation, only this warning category is switched off, with a reason in the plugin. Not in a module file.

### 3.4 Test tasks

| Task | Rule | Needs |
|---|---|---|
| `testFast` | The test starts nothing | JVM |
| `testServices` | The test starts what it needs (Testcontainers, containers of the Docker arm) | Docker |
| `testKubernetes` | The test gets a cluster | kind |
| `testStack` | The test gets a running stack | compose stack |

A module names its tier. Test T-ARC-16 fails if a module with tests has none. `build-logic` makes the tiers and cannot use them; `:build-logic:check` runs its tests. The log names each class of `testFast` when it starts, and each test of `testServices`. Tests that create containers themselves share one Gradle build service with `maxParallelUsages = 1`, so that they do not disturb each other.

---

## 4. Code style

| Language | Format | Static checks |
|---|---|---|
| Java | google-java-format in AOSP style (4 spaces) through Spotless. Support for Java 25: check when the build starts | `-Xlint:all -Werror`, Error Prone |
| Kotlin of `build-logic` | ktfmt in Google style (2 spaces) through Spotless | Warnings are errors |
| TypeScript, CSS, JSON, YAML, Markdown | Prettier, 2 spaces | ESLint with rules for types, React hooks and accessibility; `tsc` strict |
| Python | Ruff format | Ruff lint, mypy strict (T) |
| Shell | `shfmt`, 2 spaces | ShellCheck |
| SQL | by hand: one clause per line | Migration test against PostgreSQL |
| Dockerfile, workflows, chart | - | hadolint, actionlint, zizmor, kubeconform |

Two things are not checked by Prettier: `design/`, which is a reference, and Markdown, until one own pull request formats all pages at once.

Rules that a tool or `arch` checks:

- No `var` in Java. No Lombok. Explicit types (T-ARC-31).
- A class has max 300 lines, a method max 40 lines (T), counted from the line of its name to its last bracket (T-ARC-32). An exception is a line in a list with a reason. An exception that is not used any more fails.
- No boolean parameter that switches a mode in public methods (T-ARC-33). The rule reports each boolean parameter; one that is only a value gets an exception.
- Text comments say *why*, in simple English.
- Every guard has a test that fails without the guard.

Local hook: `ci/hooks/pre-commit`, switched on with `git config core.hooksPath ci/hooks`. It runs the secret scan and the file guard on the staged files. If a file in `changelog.d/` is staged, it also checks the staged fragments (part 11, section 8.3). CI stays the real gate, because a hook can be skipped.

---

## 5. CI on GitHub Actions

### 5.1 Common rules

1. Each foreign action is pinned to a full commit ID, with the version in a comment. A tool that a job downloads is checked with SHA-256.
2. `permissions: contents: read` at the top of each workflow. A job adds only what it needs.
3. `persist-credentials: false` at each checkout.
4. A text from a person (title, branch name, input) goes into a script only through `env`, never as `${{ }}` in `run`.
5. No `pull_request_target`. No self-hosted runner. No job of a pull request needs a secret.
6. `concurrency` cancels an older run of the same branch. Each job has a time limit.
7. Path filters are inside the workflow (a job `changes`), not on the trigger. A required check must always give a result.
8. Each workflow ends with a job `gate` (`if: always()`), which fails if a job of the workflow failed or was cancelled. Only the `gate` jobs are required checks.
9. Setup steps are in two composite actions: `.github/actions/setup-java` and `.github/actions/setup-node`.
10. An uploaded artifact holds test reports, screenshots with `TEST-` data and logs of a `TEST-` stack. Kept 7 days (T). Never an image, a database dump or a key.

`ci/workflow-lint.sh` (section 6) checks rules 1 and 3 to 5. A runner is `vars.CI_RUNNER` or a machine of GitHub with a fixed version. An action of this repository is named with `$/`, not `./`: so it comes from the commit and not from the folder, which an earlier step can change. No `${{ }}` stands inside `run`, also not a harmless one. The rules about gates, rights and groups are in T-ARC-27.

The settings on GitHub are in part 11, section 5. A person sets them by hand, and `ci/repo-settings-check.sh` compares them.

### 5.2 Workflows one by one

| Workflow | Trigger | Jobs | Time limit (T) |
|---|---|---|---|
| `ci.yml` | pull request, push to `master`, nightly, by hand | `static`, `self-tests-checks`, `self-tests-runs`, `self-tests-release`, `java-fast`, `java-build`, `java-services`, `java-services-parts`, `dependency-files`, `local-init`, `ui`, `docproc`, `build-test`, `gate` | 20 min, `dependency-files` 25 min |
| `security.yml` | pull request, push to `master`, weekly | one job, `security gate`, with one step per scan (part 11, section 4.2) | 10 min |
| `codeql.yml` | at night, if `master` changed; only while the repository is public (part 11, section 4.8) | `plan`, `analyze` for each language | 30 min |
| `images.yml` | pull request, push to `master`, nightly, by hand | `image-checks`, `browser-set`, `component-page`, `changes`, `browser-repeat`, `images gate` (part 11, section 4.3). From E35-06 on `master`: `build`, `scan`, `stack`, `candidate` | 20 min |
| `cluster.yml` | pull request (filter: chart, foreign images, tools) | one job, `cluster gate` (part 11, section 4.5). `kind-cilium` and `kind-open` run in `nightly.yml` from E17-28 | 45 min |
| `nightly.yml` | nightly, by hand | `commit`, `browser-full`, `stack-full`, `image-rescan`, `signatures`, `result`; later `restore`, `size-and-speed`, `alarm` (part 11, section 4.6) | 120 min |
| `watch.yml` | daily | `watch`: looks at the other workflows (part 11, section 4.7) | 10 min |
| `pipeline-numbers.yml` | each Monday | `numbers`: writes the numbers of the pipeline (part 11, section 14) | 10 min |
| `foreign-scan.yml` | each Wednesday | `scan`, `issue`: known faults in the images of other makers (section 6; part 11, section 4.13) | 15 min |
| `official-samples.yml` | pull request that changes the list or its script, weekly, by hand | `test`, `load`: the files of the tax offices (part 11, section 4.11) | 15 min |
| `ai-quality.yml` | by hand, `master` only | `official-samples` | 120 min |
| `release.yml` | by hand (always a dry run), tag `v*` | section 23 | 60 min |

The green run of a pull request is the proof of its tree. The night run of `ci.yml` and `images.yml` on `master`, with all jobs, is the second net (part 11, section 4.1).

**`ci.yml`**

| Job | Runs | Fails when |
|---|---|---|
| `static` | `ci/format.sh`, `ci/lint.sh`, `ci/wrapper-check.sh`, `ci/migration-check.sh`, `ci/test-job-scripts.sh`, `ci/self-tests.mjs` | Format, lint, changed wrapper, a planted fault in the job filter or the gate that is not found, a self-test without a job |
| `self-tests-checks`, `self-tests-runs`, `self-tests-release` | The other self-tests `ci/test-*.sh`, `ci/*.test.mjs` and `tools/*/test/` (those of the scans are in `security.yml`; part 11, section 4.1) | A planted fault that is not found |
| `java-fast` | `ci/gradle-base-check.sh build-without-docker`: `./gradlew build`, which runs `testFast` with `arch`, while Docker is stopped; `ci/openapi-check.sh` | Test, compiler warning, a fast test that needs Docker, an OpenAPI file that is not the one that the code makes |
| `java-build` | `ci/gradle-base-check.sh` with `jars`, `build-logic` and `arch`; the tests of `build-logic` (part 11, section 4.1) | Other bytes in a second build, a planted fault that the plugins do not find, a changed file that does not start `arch` |
| `java-services` | `./gradlew testServices` in three parts at the same time (part 11, section 4.1) | Test. Reports are uploaded also after a failure |
| `java-services-parts` | `ci/java-services.mjs compare` | A compiled test class ran in no part or in more than one, or a part has no test |
| `dependency-files` | `ci/dependency-files.sh check`, `ci/gradle-base-check.sh dependencies` | A hash or lock file is not the one that the command writes, or a planted wrong hash or missing entry stops nothing |
| `local-init` | `ci/test-local-init.sh` on Linux and in Git Bash. On Linux also `ci/test-local-stack.sh`, `ci/test-keycloak-realm.sh`, `ci/test-stack.sh`, which runs `testStack`, and `ci/test-keycloak-update.sh`, in four parts (`ci/local-parts.list`) | `deploy/local/init.sh` changes an existing file, prints a secret or makes a wrong certificate. The stack breaks a rule of section 10. A client takes a wrong certificate. Keycloak does not take a setting of the realm template, or a login works without the second factor. A log names a user. After an update of Keycloak on the same database, a user cannot log in as before |
| `ui` | `npm ci`, type check, ESLint, Vitest, production build, size check, `ci/test-browser-frame.sh` | A file is over its budget in part 08, section 20, or a listener of the browser tests misses a planted fault |
| `docproc` | Install from `requirements.txt` and `dev/requirements.txt` with hashes, Ruff, mypy, pytest. It first plants a package without a hash, a format error, a fault of Ruff and a type error, and each must be found | Test, or empty OCR language |
| `build-test` | `ci/test-build.sh` | The build reads a document, takes a wrong JDK or Node, or does its work two times |

**`images.yml`**

Four jobs with images, `image-checks`, `browser-set`, `component-page` and `browser-repeat` (part 11, section 4.3). Each one, and each part of `browser-set` and `browser-repeat`, builds the images itself, so no image leaves its machine. This follows rule 4 of section 1. The job `images gate` reads the results of all four, and of `changes`. It also compares the names of the browser tests that the two parts of `browser-set` ran.

1. Build: `ci/build.sh` builds all own images for `linux/amd64`. No push.
2. Rules and scan: `ci/image-scan.sh` (section 6), and `ci/image-rules.sh`: user is not root, no file with the rights of its owner or group (setuid, setgid) and none that all can write, no shell in `agent`, `gateway` and `docproc`, no package manager and no network tools in `docproc`, start options of section 7.3, labels, licence files, no file and no variable with a secret, also in a layer below. Compilers count as network tools. The self-test `ci/test-image-rules.sh` plants a fault for each rule (T-OPS-09).
3. Start: `ci/test-images.sh` starts `vault-service` with a database and its command `migrate`, `ci/test-web.sh` starts `web`, and `ci/test-web-proxy.sh` starts it with a small test service behind it.
4. Browser: `ci/component-page.sh` in its own job, and in the two parts of `browser-set`, `ci/browser-set.sh` starts the local stack and runs the browser tests `@pr`. Its planted faults run in the job of the component page. Later one path: login, first run, upload, read, lock, unlock.
5. Marker search: `ci/search-stack.sh` makes a backup of this stack and searches it (part 10, section 7.2). Then it stops the stack and searches its logs and disks (part 10, section 8). `ci/export-proof.sh` does the same for a part of an export, with the stack in the job `component-page`, and reads the export with a program that knows only its `README.txt`.

It is red when an image does not build or start, breaks a rule of step 2 or has writable files, when `web` sends a wrong header, writes a body to a file or forwards a wrong path (section 9), when a browser test is red, when the marker search finds something or could not read a place, or when a planted fault is not found. A finding of the scan is only a warning here. The other tests of `testStack` run in `local-init` of `ci.yml`.

**`cluster.yml`**

The first two are steps of the job `cluster gate`:

- `chart`: `ci/test-chart.sh`: `helm lint`, kubeconform with schema files from the repository, and the rules of section 14.6 with their planted faults.
- `kind-calico`: `ci/build.sh`, then `ci/test-cluster.sh`: a cluster of kind with two nodes and the network plugin Calico, which enforces network rules. First the network rules of the chart with small pods in the place of the services: each path without the rules, then each path with them. Then the whole chart with its bundled services (T-OPS-04). It is red when a path of section 15 is closed, when another one is open, when the test does not see it open without the rules, or when a workload does not become ready. From E17-27 also `testKubernetes`, one `SCAN` job from start to end, and the network probe from each namespace.
- `kind-cilium`: the same on another network plugin.
- `kind-open`: a cluster that does **not** enforce rules. The runner must refuse to start. The own network of kind enforces them (seen with 0.33.0), so this cluster needs another one.
- gVisor in kind: not verified. The gVisor test runs on the k3s test system by hand until then.

**`ai-quality.yml`** uses the GitHub environment `ai-quality`. It holds the AI key, permits only `master`, and needs the approval of the owner for each run. The job prints only total scores (NFR-43).

### 5.3 When the repository becomes private

Facts seen in the GitHub documents on 23.12.2026; check again before the change.

| Part | Public | Private | What stays without a paid plan |
|---|---|---|---|
| Runners | free, 4 CPU, 16 GB | paid minutes, 2 CPU, 8 GB | Same workflows, longer time limits; `java-services` and `images` get one Gradle worker |
| CodeQL and the Security tab | free | needs GitHub Code Security | `codeql.yml` stops. Semgrep, Error Prone and Ruff stay as gates |
| GitHub secret scanning and push protection | free | needs GitHub Secret Protection | gitleaks in the hook and in CI |
| Dependency review action | free | paid | `osv-scanner` on the lock files |
| Required checks, branch rules | available | depends on the plan, not verified | `ci/merge-check.sh` reads the check results before a merge |

`ci/private-mode-check.sh` runs in `security.yml` today. It fails if a gate exists only as a GitHub function: each required check must have a script in `ci/`. The list is `ci/required-checks` (part 11, section 12).

---

## 6. Security scans

| Scan | Script | Tool | Blocks when | Exceptions |
|---|---|---|---|---|
| Secrets | `ci/secret-scan.sh` | gitleaks binary, full history | any finding | `.gitleaks.toml`, by exact value with a reason. No path is excluded, also not Markdown |
| Private data | same | own gitleaks rules: Swiss AHV number (`756.` form), Swiss IBAN, form of the vault code and of the recovery key (part 01), private key blocks. The form counts: gitleaks cannot calculate a check digit | any finding | Only values that start with `TEST-` or `CANARY-`, and the published examples of part 01, section 7.1 |
| File types | `ci/file-guard.sh` | shell | document or image outside the permitted folders; file over 5 MB | list in the script |
| Own code | `ci/semgrep.sh` | Semgrep, image by digest, rule sets `p/default` and `p/secrets`, own rules in `ci/semgrep/`, metrics off | a finding that the change brings in (`--baseline-commit`). The weekly run shows all and stays green. In a pull request also a comment without rule ID or reason | comment `nosemgrep: <rule ID> <reason>` |
| Dependencies | `ci/dependency-scan.sh` | osv-scanner on Gradle lock files, `package-lock.json`, `requirements.lock`, `requirements.txt`. `ci/lock-packages.sh` reads them, also those of the build itself | HIGH or CRITICAL with a fixed version, and malware (`MAL-`), which has neither a number nor a fixed version | `ci/exceptions/dependencies.yaml` |
| Images | `ci/image-scan.sh` | Trivy, exit code 1 | HIGH or CRITICAL with a fixed version. It stops the candidate and the release, not the merge: there, `ci/image-scan.sh warn` makes a finding and an old database a warning. A database that does not load or has no date, a scan that stops, a missing parts list and a bad exception are red there too | `ci/exceptions/images.yaml` |
| Images of other makers | `ci/image-scan.sh foreign`, each week | Trivy on each row `foreign` of `ci/image-programs`, by the digest of `deploy/images.lock` | no finding, because often only the maker can repair it. A finding (HIGH or CRITICAL with a fixed version) is a line in the issue "Faults in foreign images", and a CRITICAL one stops a release. Red is a scan that did not run, an old database, a planted old version that it does not find, and a bad exception | `ci/exceptions/foreign-images.yaml` |
| Workflows | `ci/workflow-lint.sh` | actionlint, zizmor, own rules in `ci/workflow-rules.jq`; in all scripts: a login to a registry, except in the files of a short list | any finding | zizmor: comment with reason beside the line. The own rules have none, and a settings file of a tool is refused |
| Licences | `ci/licence-check.sh` | osv-scanner and deps.dev for Java, npm and Python; later the list of the models | a licence that is not in `ci/licences/permitted`, or a library without a known licence | `ci/exceptions/licences.yaml` |
| Chart | `ci/test-chart.sh`, Trivy config scan | - | rule of section 14.6 | comment in the chart |

**Exceptions have an end date**, max 90 days (T). Only an exception of the secret scan has none, because the value stays in the history:

```yaml
- id: TEST-ADVISORY-0000
  where: vault-service
  reason: not reachable, the class is not on the path
  until: 1970-01-01
```

`id` is the ID of the finding, for a library also its CVE. `where` is the folder of the lock file, `.` for the top level; for an image it is the name of the image. For an image, `<id>@<version>` is an exception for this version only: the next version is checked again. For a program in Go, `<id>@<version>@<file>` is only for this file: the same fault in another program of the image still counts. An entry after its date, or an entry that no scan uses, fails the check. All files in `ci/exceptions/` have this form, and `ci/check-exceptions.sh` reads them.

**Licences.** `ci/licences/permitted` has two kinds of rows: `image` for a library that may be in an image, `build` for one that only builds or tests. A lawyer checks the rows for copyleft before the launch. A library is in an image when it is on the `runtimeClasspath` of a module, in `docproc/requirements.txt`, or in `ui/package-lock.json` and not only for development. `arch`, `stack-tests`, `fake-ai` and `build-logic` are in no image. When deps.dev cannot name a licence, a person reads it and adds a row with the address to `ci/licences/known`; a row that nothing needs fails. The script also writes one text for each Java and npm library of the images to `build/licences`, and a library without a text fails. It loads them from Maven Central, or from the mirror of Maven Central at Google when that is busy, and compares each with the hash in Git. Python packages bring their texts in their installed folder. `docproc.Dockerfile` adds the text of one that brings none, and `ci/test-images.sh` looks at each.

**Lists for each build:** SBOM (CycloneDX) per image, which `ci/image-scan.sh` writes to `build/sbom/<image>.cdx.json`. `ci/image-scan.sh sbom <file>...` scans such lists with the newest database instead of the images. A program that came into an image without a package, for example Python or Java, is invisible for the scanner. It is a row in `ci/image-programs`: the scan reads its version from `deploy/images.lock` and adds it to the parts list. An image with Java or Python without its row stops the scan, and so does a base with one of them that no image uses. Also `docproc/models.lock` with name, version, source, SHA-256 and licence of each model file (NFR-63).

**Age of the scanner database.** Trivy also works with an old list of faults and does not say so. A new fault is then missing, and the scan would say "no fault". So `ci/image-scan.sh` prints the date when each database was made (`UpdatedAt`), and not the one of the download. The list of faults may be 48 hours old (T), and the list with the names of JAR files 168 hours (T). Their makers build both each day. An older one, one without a readable date and one from the future is no result: exit code 2, also for a release. Only for a merge an old one is a warning, because else a stop at the maker would stop each pull request. The date says when the list was put together. It does not show that each source in it was up to date.

**Images of other makers** are the ones that the local stack or the chart starts and that we do not build: PostgreSQL, SeaweedFS, Keycloak and ClamAV, which loads the signatures. T-ARC-49 is red for such an image without a row `foreign` in `ci/image-programs`. Their main program can have no package that the scanner knows. So the row names it, and the scan looks up the version of the image. The list of faults that the scanner uses for such programs has no ClamAV, so its row has a `-`. For this image only its packages are scanned, and nobody sees a fault of ClamAV itself when it is no package there. The row also has an old version with a known fault. The scan must find this fault first, or it is red: a program with a new name in the database would else look like one without a fault. The issue holds only public facts: name and version of the image, part, ID of the fault, repaired version. An open CRITICAL finding stops a release: `ci/release-check.sh` scans these images again (part 11, section 10.2). A HIGH one stops nothing. The severity is the one value that Trivy chooses from its sources. If another source calls the same fault CRITICAL, it still counts as HIGH here, and nobody is told. A fault without a severity stops nothing: it is only a `note` in the log. The way on is a repaired image, or an entry with a reason and an end date. Such an entry is for one fault, one version and, for a program in Go, one file: `<id>@<version>@<file>`. A shorter ID accepts nothing here. For a part that is not in a Go program, `<id>@<version>` counts for each file of this image that holds the part in this version. **A CRITICAL fault without a repaired version does not stop a release.** The summary of the job `check` only shows it, so a person sees it before the approval. It also names each image with a `-`.

**One accepted fault, until 20.3.2027:** CVE-2025-68121 in `usr/local/bin/gosu` of PostgreSQL, built with Go 1.24.6 (artyomsv/scrivener#1315). The image starts this program only as root. `ci/test-local-stack.sh` and `ci/test-cluster.sh` look at the user of process 1 and of the start, and the first one also starts PostgreSQL without the program. After this day the weekly scan is red and a release stops.

**Dependabot:** Gradle, npm (`ui`, `e2e`), pip (`docproc`, `docproc/dev`), GitHub Actions, and Docker for **each** folder with a Dockerfile. Waiting time 7 days; security updates do not wait. Test T-ARC-18 compares the folder list with the repository. No automatic merge. `deploy/images.lock` is checked weekly by `ci/image-updates.sh`, which prints newer digests: of the same version when it was built again, and of the newest version with the same first number. It changes no file.

---

## 7. Images

### 7.1 List

| Image | Final base | User | Shell | Writable |
|---|---|---|---|---|
| `web` | official `nginx` 1.30 Alpine, slim | 101 | yes (start script) | `/tmp` in memory |
| `vault-service` | Temurin 25 JRE, Alpine | 10010 | yes | `/tmp` in memory, 64 MB (T) |
| `sandbox-runner` | same | 10011 | yes | `/tmp` in memory, 64 MB (T) |
| `gateway` | small image with glibc, CA files and an own Java runtime from `jlink`. Also holds `sandbox-probe` | 10002 | **no** | `/tmp` in memory, 16 MiB (T) |
| `agent` | same base as `gateway` | 10001 | **no** | `/work`, `/tmp` in memory |
| `docproc` | empty; only the files that the program needs, taken from Python slim. Content: part 04, section 20 | 10001 | **no**; also no package manager, no program curl, wget or git, no compiler. ClamAV is only the program `clamscan` | `/work`, `/tmp` in memory |
| `ops-tools` | PostgreSQL 18 client, `rclone`, `age` | 10012 | yes | `/tmp` in memory |

Users and memory folders of the three sandbox images follow part 04, section 15.2.

`ops-tools` runs only short jobs: database start-up script, backup, restore, log clean-up. It never opens content and holds no crypto of the vault. Its scripts are in `/ops`: those of `deploy/ops/`, `01-roles.sh` with `passwords.sh` of `deploy/postgres/`, and the realm template of `deploy/keycloak/`. For the bundled services of the chart it also holds `pg_hba.conf`, and in `/ops/keycloak` the start script of Keycloak with the list of refused passwords. Its base is the Alpine of `deploy/images.lock`; the tools are packages of Alpine, which `apk` checks by their signature. They have no fixed number, as the system packages of the other bases: Alpine deletes old versions, so a number would stop the build one day. The image has no default job.

The base for `gateway` and `agent` (for example a distroless image with glibc): check when the build starts. A glibc base is safer for `jlink` output from the Temurin JDK than Alpine.

### 7.2 Build

`ci/build.sh` first makes all outputs on the machine, then the images (part 11, section 9.1). A Dockerfile only copies finished files.

- One Dockerfile for the four Java images: `deploy/images/java.Dockerfile`, with one stage per image. One for `web`, one for `docproc`, one for `ops-tools`. The packages of `docproc` are installed in its base, because only a base has a network. `bases.Dockerfile` holds the base images.
- `docker-bake.hcl` lists all targets. Test T-ARC-15 compares it with README 3.3 and section 7.1, and finds a Dockerfile that runs Gradle or npm.
- `.dockerignore` starts with `*` and then permits names. So private files on a developer machine never enter a build.
- An image has no network while it is built. Only a base can load something.
- Quarkus output is copied in four layers, `lib/` first.
- The base images are pinned by digest in `deploy/images.lock`. The package update of the base system is only in `bases.Dockerfile`, and never comes from a cache.
- Labels: title, full commit ID, licence "All rights reserved", source. No version (part 11, section 9.1). The source label links the package to this repository (part 11, section 9.6). The labels of a foreign image do not get into ours.
- `LICENSE`, `NOTICE` and the licence texts of third-party parts are in `/licenses`. Those of the libraries come from `ci/licence-check.sh` (section 6).
- On the own machine the images have the names `vault-service:local` and `web:local`. The compose file uses these names.

```dockerfile
# deploy/images/java.Dockerfile (short form)
FROM base-jre AS vault-service
COPY --link --chown=0:0 vault-service/build/quarkus-app/lib/ /app/lib/
COPY --link --chown=0:0 deploy/images/java.options /app/
COPY --link --chown=0:0 vault-service/build/quarkus-app/quarkus-run.jar /app/
COPY --link --chown=0:0 vault-service/build/quarkus-app/quarkus/ /app/quarkus/
COPY --link --chown=0:0 vault-service/build/quarkus-app/app/ /app/app/
USER 10010:10010
ENTRYPOINT ["java", "@/app/java.options", "-jar", "/app/quarkus-run.jar"]
```

The file is `deploy/images/java.options` (section 7.3). Files in `/app` belong to root and are not writable for the process.

### 7.3 Java start options

`java.options` for `vault-service`. `ci/image-rules.sh` holds the same list and refuses any other line, so a change needs both. It also starts Java with the file: Java stops at a name that it does not know, and a warning about an old name is red too.

```text
-XX:MaxRAMPercentage=65
-XX:+ExitOnOutOfMemoryError
-XX:-HeapDumpOnOutOfMemoryError
-XX:+DisableAttachMechanism
-XX:-CreateCoredumpOnCrash
-XX:-UsePerfData
-XX:ErrorFile=/tmp/java_error.log
-Djava.io.tmpdir=/tmp
```

Not permitted in any image or stage: `-agentlib:jdwp`, `-javaagent`, `-XX:StartFlightRecording`, `-XX:+HeapDumpOnOutOfMemoryError`, `com.sun.management.jmxremote`. The variables `JAVA_TOOL_OPTIONS` and `JDK_JAVA_OPTIONS` can add options from outside. So the start-up check reads the real options of the running process (section 13), not only the file.

`agent` and `gateway` use the same list with other memory values (L39). `gateway` has `-Xmx72m` in place of the first line: below about 250 MiB, Java ignores `MaxRAMPercentage` and takes half of the memory, and with 96 MiB of heap the program can need more than its 192 MiB.

---

## 8. Certificates and TLS

All connections use TLS (NFR-07). TLS 1.3 is preferred, 1.2 is the minimum. `vault-service` takes only 1.3 (measured in the local stack).

| Connection | Certificate of | Local | Kubernetes |
|---|---|---|---|
| Browser -> `web` | app host | Local CA | cert-manager, public CA |
| Browser -> Keycloak | Keycloak host | Local CA | cert-manager, public CA |
| `web` -> `vault-service` 8443 | `vault-service` | Local CA, `web` checks name and CA | Cluster CA (cert-manager), checked |
| runner, gateway -> `vault-service` 8444 | `vault-service` | same | same |
| `vault-service` -> PostgreSQL | `postgres` | `sslmode=verify-full` | same |
| `vault-service` -> S3 | `s3` | Local CA | Cluster CA, or public CA of the host |
| `vault-service`, runner -> Keycloak | Keycloak | Local CA | Cluster CA |
| sandbox -> gateway | one certificate per unit | part 04 | part 04 |
| gateway -> AI provider | provider | public CA list of the image | same |
| Prometheus -> 9000 | service certificate | - | Cluster CA |

Rules:

- No client in our code has a switch that skips the certificate check. Semgrep has an own rule for it, `ci/semgrep/certificates.yml`.
- `web` ends the browser connection and makes a new TLS connection to `vault-service`. `web` is our own image and logs no body and no cookie.
- **No other proxy may open the traffic.** In Kubernetes the ingress passes TLS through by host name (SNI), or `web` and Keycloak have their own load balancer. An ingress that ends TLS is not permitted: it would see the unlock key, and it may write large bodies to disk.
- The local CA is made by `deploy/local/init.sh` in a container, once per machine. Its private key stays in `deploy/local/secrets/`, is ignored by Git, and may sign only `localhost` names (name constraint). So each service also has such a name in the local container network: `vault-service.localhost`, `postgres.localhost`, `s3.localhost`. A person adds the CA to the browser by hand.
- A password app can refuse to fill in the vault code on a page with a certificate warning: not verified, the test by hand is open (spike 1, [record](../spikes/spike-1-vault-code.md)). A user must also never learn to click such a warning away, because a false website can take a pasted code. The runbook says to install the CA first.
- `vault-service` reads its certificate and private key as PEM files from `docvault.tls.certificate` and `docvault.tls.key`. They have no default. Port 9000 uses them too.
- Lifetimes: local 1 year, cluster 90 days with automatic renewal. Services read a new certificate without a restart (Quarkus TLS registry reload: not verified). If this does not work, `vault-service` restarts at night, and users unlock again only if their session is over (state `DORMANT`).

---

## 9. The `web` proxy

`web` serves the static files and forwards `/api`. Nothing else is forwarded: `/internal`, `/job`, `/q` and `/ai` give 404.

The configuration is `web/nginx.conf`. At the start, `web/start.sh` checks the names of the table, writes them into the configuration in `/tmp` and starts nginx. A wrong or missing name stops the start. The certificate is `/run/tls/tls.crt`, its key `/run/tls/tls.key`, and the CA of the service `/run/tls/ca.crt`.

| Variable | Content |
|---|---|
| `DOCVAULT_PUBLIC_HOST` | Host name of the app, in small letters, without a port |
| `DOCVAULT_PUBLIC_HOST_PORT` | The same with the port, as the browser sends it in `Host`. Without a port if it is 443 |
| `DOCVAULT_UPSTREAM` | Name and port of `vault-service`. `web` compares the name with the certificate. Local: `vault-service.localhost:8443`. Cluster: the full name of the service, because nginx does not use the search list of `/etc/resolv.conf` |

```nginx
# short form. The blocks for the headers, static files and other host names are left out
http {
  map $uri $docvault_route { default static; "~^/api(/|$)" api; }
  log_format safe escape=json
    '{"ts":"$time_iso8601","service":"web","route":"$docvault_route","method":"$request_method",'
    '"status":$status,"seconds":$request_time,"requestId":"$upstream_http_x_request_id"}';
  access_log /dev/stdout safe;
  error_log  stderr crit;

  client_max_body_size      50000000;     # L11
  client_body_buffer_size   64k;
  proxy_request_buffering   off;          # no upload on disk
  proxy_buffering           off;          # no download on disk
  proxy_max_temp_file_size  0;
  proxy_http_version        1.1;
  large_client_header_buffers 4 32k;      # login cookie
  proxy_buffer_size         16k;
  proxy_buffers             8 16k;        # without this line nginx does not start

  proxy_ssl_verify               on;
  proxy_ssl_trusted_certificate  /run/tls/ca.crt;
  proxy_ssl_name                 $proxy_host;         # the name of DOCVAULT_UPSTREAM
  resolver ${DOCVAULT_RESOLVER} valid=2s;             # the name server of the container
  resolver_timeout          2s;
  proxy_connect_timeout     2s;           # only until the TLS connection is there
  proxy_next_upstream_timeout 2s;         # then no try with a second address
  proxy_set_header Host              ${DOCVAULT_PUBLIC_HOST_PORT};
  proxy_set_header X-Forwarded-Host  ${DOCVAULT_PUBLIC_HOST_PORT};
  proxy_set_header X-Forwarded-Proto https;
  proxy_set_header X-Forwarded-For   $remote_addr;
  proxy_set_header X-Forwarded-Port  "";              # not sent. Also -Prefix, -Ssl and Forwarded

  limit_req_zone $server_name zone=open_paths:1m rate=50r/s;     # one counter for all clients (03, section 7.3)
  limit_req_status 429;
  map $request_uri $docvault_plain_path { default ""; "~^/api/[A-Za-z0-9/_-]*(\?|$)" yes; }

  server {
    listen 8443 ssl;
    server_name ${DOCVAULT_PUBLIC_HOST};
    set $docvault_upstream ${DOCVAULT_UPSTREAM};
    error_page 413 429 502 504 @no_body;

    location ~ ^/(internal|job|q|ai)(/|$) { return 404; }
    location = /api { return 404; }       # without it: 301 to /api/
    location ~ ^/api/(public-config|me)/?$ {
      if ($docvault_plain_path = "") { return 404; }
      limit_req zone=open_paths burst=100 nodelay;
      proxy_pass https://$docvault_upstream;
    }
    location /api/ {
      if ($docvault_plain_path = "") { return 404; }
      proxy_pass https://$docvault_upstream;
    }
  }
}
```

- `$docvault_route` is only `api` or `static`. The log never holds a path, a query, an address or a cookie. `requestId` is the random ID of the service, and empty if `web` answered itself.
- **Paths:** nginx chooses the block by the decoded path, but it forwards the path as it came. With `%2f` and `..`, a path can look like `/api` for nginx and like `/internal` for the service. So `web` forwards only paths under `/api/` with letters, digits, `/`, `-` and `_`. All paths of part 03 have this form. Each other one gets 404.
- `X-Forwarded-For` is set new and not extended, because `web` is the first proxy. If the ingress passes TLS through, the client address is the address of the ingress. The limits of the app count per user, not per address, and the limit in `web` counts all clients together. So this is enough.
- The service trusts the forward headers of `web`. So `web` also drops `Forwarded`, `X-Forwarded-Port`, `X-Forwarded-Prefix` and `X-Forwarded-Ssl` of a client.
- A request with another host name gets 421 from a second server block. The host is required, not optional.
- No `proxy_set_header` inside a `location`: nginx then drops all outer ones.
- **Address of the service:** the name is in a variable, so nginx looks for it at a request and not at the start. `web` starts without the service, and forgets the old address after max 3 seconds (T): nginx counts in full seconds. A request just before the end can wait 2 seconds more for the old address. **The price:** a name server that is away for more than 3 seconds gives 502, also when the service runs. Without `valid=2s`, Docker lets it keep the old address for 10 minutes. Each worker process of nginx keeps the address for itself. So in the first 3 seconds after the return of the service, one request can work and the next one can still get 502. In the local stack this also happens when the address stays the same: while the container is away, the name server of the host can answer with 127.0.0.1 for a `*.localhost` name (seen on the machines of GitHub), and then `web` asks itself. It refuses its own certificate, because the name is wrong.
- **A service that is away:** `web` gives 502 or 504 after at most 4 seconds (T): 2 for the name and 2 for the connection with its TLS part. So screen X2 comes after at most 5 seconds (T). This limit does not count for an upload or a long answer. `ci/test-web-proxy.sh` stops the service and also lets it hang.
- `client_max_body_size` is the exact limit of L11. A larger body gives 413; the UI maps a 413 without a JSON body to `file_too_large`.
- Errors of `web` itself on the way to the service (413, 429, 502, 504) have no body. A 429 has `Retry-After: 1`.
- A service with a wrong name, or with a certificate of another CA, gives 502.
- Files with a hash in the name (`/assets/`) have `Cache-Control: max-age=31536000, immutable`. All other answers have `no-store`: `/index.html`, `theme.js` and each error page. A missing file in `/assets/` gives 404 and never the start page.
- Scripts, styles and HTML are compressed with gzip. Answers of `/api` are not: the size of a compressed answer can show parts of its content.
- All headers stand on one level, `http`. nginx drops them where a server or a location adds a header of its own. `ci/test-web.sh` and `ci/test-web-proxy.sh` (T-OPS-10) compare them with the table below.
- **Headers on `/api`:** part 03, section 1, lists those that the service sets. `web` adds each header of the table below that the answer does not have. So no header comes twice, the strict policy of the service wins, and an answer without the headers of the service gets those of `web`.
- **No file:** `ci/test-web-proxy.sh` sends 50,000,000 bytes slowly in both directions, and reads all open files and `/tmp` of the container again and again (first part of T-UPL-02). The second part, with `vault-service` behind `web`, is in part 10, section 8.

Headers of all answers of `web` itself, also of error pages.

| Header | Value |
|---|---|
| `Content-Security-Policy` | `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:; font-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'; object-src 'none'; require-trusted-types-for 'script'` |
| `Strict-Transport-Security` | `max-age=31536000`. For `localhost` and names below it: not set, so that other local projects still work |
| `X-Content-Type-Options` | `nosniff` |
| `Referrer-Policy` | `no-referrer` |
| `Cross-Origin-Opener-Policy` | `same-origin` |
| `Cross-Origin-Resource-Policy` | `same-origin` |
| `Permissions-Policy` | `camera=(self), clipboard-write=(self), accelerometer=(), autoplay=(), clipboard-read=(), display-capture=(), encrypted-media=(), fullscreen=(), gamepad=(), geolocation=(), gyroscope=(), hid=(), idle-detection=(), keyboard-map=(), local-fonts=(), magnetometer=(), microphone=(), midi=(), payment=(), picture-in-picture=(), publickey-credentials-create=(), publickey-credentials-get=(), screen-wake-lock=(), serial=(), storage-access=(), sync-xhr=(), usb=(), window-management=(), xr-spatial-tracking=()` |

`Cross-Origin-Embedder-Policy` is not sent, because it only switches on functions that the app does not use (`SharedArrayBuffer`, more exact clocks), and a later worker without it would not start.

`camera` is for the QR scan, `clipboard-write` for the "Copy" buttons (part 08). All others in the list are off. A function that is not in the list keeps the default of the browser: Chromium writes a line to the console for a name that it does not know, for example for `bluetooth`. The app uses no such function.

`form-action 'self'` can block a redirect to Keycloak after a form; the login uses a normal link, so it is not affected. The form of the vault code never leaves the page: a script stops the sending and takes the code out of the field (part 08). Trusted Types works on the start page (`ci/browser-set.sh`); for the parts of React Aria see part 08, section 21. If the last directive breaks a library, it is removed in a pull request with a security note; the other directives stay.

---

## 10. Local stack

`deploy/local/compose.yml` is the only full compose file. `compose.e2e.yml` is a small overlay for the browser tests (part 11, section 7.1), and `compose.restore.yml` one for a restore (section 21): the job `restore`, and the old database for reading. The names of the buckets `vault` and `control` and of the volume of PostgreSQL stand in `.env`, because a restore takes new ones. All ports bind to `127.0.0.1`.

### 10.1 Services

| Service | Image | Networks | Notes |
|---|---|---|---|
| `web` | own | `edge`, `app` (name `web-proxy`), `identity` (name `app.localhost`) | Port 8443. Starts after `vault-service` |
| `keycloak` | Keycloak 26.8.4, normal start mode, not `start-dev` | `edge`, `identity` (name `id.localhost`), `data` | Port 8444, own database `keycloak`. Starts after `db-init`. Details below |
| `postgres` | PostgreSQL 18 | `data` (name `postgres.localhost`) | TLS on, a connection without TLS is refused (`deploy/postgres/pg_hba.conf`). Volume. No port on the host |
| `s3` | SeaweedFS 4.58 | `data` (name `s3.localhost`) | TLS, a client without a key is refused. Volume. No port on the host. Details below |
| `db-init` | `ops-tools` | `data` | `deploy/ops/db-init.sh`: databases, roles, buckets. Runs at each `up` and ends. Safe to repeat. Details below |
| `migrate` | `vault-service`, command `migrate` | `data` | Runs Flyway with the owner role, then ends. Starts after `db-init` |
| `backup` | `ops-tools` | `data` | **Profile `backup`**, so `up` does not start it. `deploy/ops/backup.sh` (section 20.2). A person makes its public key (`deploy/local/README.md`) |
| `log-clean` | `ops-tools` | `data` | **Profile `log-clean`**, so `up` does not start it. `deploy/ops/log-clean.sh`. Details below |
| `vault-service` | own | `app`, `identity`, `data`, `docvault-jobs` (name `vault-service.localhost`) | Starts after `migrate`, `s3` and `keycloak`. The only proxy that it trusts is `web-proxy` |
| `sandbox-runner` | own | `identity`, `docvault-jobs` | **Profile `sandbox`**. Only service with the Docker socket |
| `signatures` | ClamAV 1.4.7 | `edge` | Profile `sandbox`. `deploy/signatures/signatures.sh` runs `freshclam` once a day (section 14.4). Volume `clam-signatures`. No secret, no port |

All networks except `edge` and `ai-out` are `internal`. So `vault-service` has no way to the internet. The runner connects each gateway to `docvault-jobs`, and gateways of unit B also to `docvault-ai-out`; both and the networks of a unit are in part 04, section 15.1.

**The Docker socket gives root power on the host.** So the runner is behind a profile: a plain `up` never mounts the socket. Without the profile, uploads work and jobs stay `QUEUED`.

**User of the containers.** The secret files have the mode 600 and belong to the person who ran `init.sh`. Compose mounts a secret file as it is; it cannot change the owner or the mode. So the user of an image cannot read it, and root without capabilities cannot either (`ci/test-local-stack.sh`). Therefore each service of the local stack that gets a secret runs with the user and group ID of this person. `init.sh` writes them to `.env` and refuses to run as root.

- Other ways were refused: mode 644 lets every user of the computer read the secrets, and a start as root that copies them needs capabilities.
- What this costs: a process that breaks out of a container has the rights of this person, not of an unknown user. This is only for the local stack. The chart keeps the user of the image (section 7.1).
- An own image must work with any user ID: it writes only to its volumes and to `/tmp`, and a folder for a volume has the mode 1777 in the image.
- Docker Desktop shows each file of the host as a file of root with the mode 777. PostgreSQL refuses such a private key, so its container makes a copy with the mode 600 in memory. On Windows the folder of the repository protects the files (section 10.2).
- Docker without root (rootless mode) maps user IDs in another way. It is not supported.

**`db-init`.** It makes only what is missing, so a second run changes nothing. A new password file replaces the password of its role.

- Databases: `docvault` for the app, and `keycloak`. Buckets: `vault`, `corpus`, `control`, `backup` and `backup-control`. The last two stand for the backup place and for the place of the copied delete list (section 20.3); only in the local stack they are on the same storage.
- Roles: the five of part [02](02-data-model.md), section 2, by `01-roles.sh`. Two more for Keycloak: `keycloak` owns the database `keycloak`, is no superuser, and cannot connect to `docvault`. `keycloak_backup` is for the backup job: a member of `pg_read_all_data` that cannot connect to `docvault`. The five roles cannot connect to `keycloak`.
- It connects as the superuser of PostgreSQL and with the S3 key "admin". Only the two storages themselves also get them, and no secret is in its log.
- `db-init` and `migrate` have no restart. If one fails, the services after it do not start.
- The own images are only on this computer, so Compose never looks for them in a registry (`pull_policy: never`).

**`log-clean`.** It deletes the lines of the access log that are older than L70, as the role `docvault_logclean`. The CronJob of the chart runs the same command each day (section 14.2). `ci/log-clean-cases.sh` checks the points here.

- Which lines are old stands only in the policy of the table (part [02](02-data-model.md), section 7.3). The script has no setting for it. It also fixes the role, the database, the check of the certificate and the time zone, so the environment cannot change them.
- The output is `log-clean.sh: deleted <number>`. It holds no ID and no time of a line.
- An error is a code and exit code 1: `config_not_valid` with the name of the setting, or `delete_failed`. A message of `psql` is never shown. Nothing is deleted then, because all is one statement.
- In the local stack nobody starts it each day. `deploy/local/README.md` has the command.

**SeaweedFS.** One process holds the master, the volume, the filer and the S3 part. Only the S3 part asks for a key and has TLS. So the others listen only on 127.0.0.1 inside the container. `ci/test-local-stack.sh` checks this and all points here.

- The image works with any user ID. Its folder `/data` belongs to the user 1000, so the volume is mounted at `/var/tmp`, which has the mode 1777 in the image.
- Five S3 keys (section 12.2). The container makes the file with the keys in memory at the start. Names of the keys: `app`, `backup`, `backup_read`, `backup_status` and `admin`.
- Port 8333 is S3. Port 18333 opens with it and cannot be switched off. It wants a client certificate, and `init.sh` makes none, so it refuses every client.
- curl leads each `*.localhost` name to its own machine and does not ask the network. A script in a container needs its option `--connect-to`. The normal name lookup of the image finds `s3.localhost`.
- The report of anonymous numbers to the makers of SeaweedFS is off.

**Keycloak.** `deploy/keycloak/start.sh` runs in the image of Keycloak. `ci/test-stack.sh` checks the points here.

- Keycloak writes its own program again when its settings change. The root is read-only, so a copy of this part is in `/tmp`, in memory. Each start needs about a minute.
- The script fills the realm template with `deploy/ops/keycloak-realm.sh` at each start, in memory. So the secrets of the clients reach no volume.
- The first account in the realm `master` is a client, `docvault-setup`, with the secret `keycloak_admin`. It is no person, because a person would need a second factor. `create-user.sh` uses it. For the admin console, an operator makes an account for himself with a second factor.
- Keycloak reads this secret and the realm file only when its database is empty.
- The image has no curl. The small client `deploy/keycloak/LocalClient.java` does the health check, makes a user and gives an older realm its new scope (runbook R10). It trusts only the local CA.

```yaml
name: docvault

x-hard: &hard
  user: "${DOCVAULT_UID:?run init.sh}:${DOCVAULT_GID:?run init.sh}"   # below
  read_only: true
  cap_drop: [ALL]
  security_opt: ["no-new-privileges:true"]
  ulimits: { core: 1 }           # not 0, see part 04, 15.2
  restart: unless-stopped
  logging: { driver: json-file, options: { max-size: "10m", max-file: "3" } }

services:
  vault-service:
    <<: *hard
    image: vault-service:local
    mem_limit: 4g
    memswap_limit: 4g            # equal to mem_limit = no swap
    tmpfs: ["/tmp:size=64m,mode=1777,noexec,nosuid"]
    environment:                 # and the addresses, certificates and password files
      DOCVAULT_PUBLIC_ORIGIN: ${DOCVAULT_PUBLIC_ORIGIN:?delete .env and run init.sh}
      DOCVAULT_PACKS_ENABLED: ch-zh-tax
      DOCVAULT_CORPUS_SIGNING_KEY: /run/secrets/corpus_signing_key
    secrets: [corpus_signing_key, db_app, db_worker, oidc_accounts, oidc_web, s3_app, tls_ca, tls_vault_service_crt, tls_vault_service_key]
    networks: [app, identity, data, jobs]
    depends_on:
      migrate: { condition: service_completed_successfully }
      s3: { condition: service_healthy }
      keycloak: { condition: service_healthy }
    healthcheck:
      test: [CMD, sh, -c, "..."]   # below

networks:
  edge: {}
  app: { internal: true }
  identity: { internal: true }
  data: { internal: true }
  jobs:
    name: docvault-jobs
    internal: true
    driver_opts: { com.docker.network.bridge.gateway_mode_ipv4: isolated }   # part 04, 15.1
    labels: { docvault.role: jobs-network }   # the runner uses only a labelled network
  ai-out: { name: docvault-ai-out }
```

- A service gets a secret when its code reads it.
- The health check asks `/q/health/ready` on port 9000 with `openssl s_client` and wants our CA and the right name. The small `wget` of the image cannot check a CA.
- `web` has no health check: its image has no client for TLS. It starts last, so `up` ends when the app is ready.

### 10.2 First start

```bash
deploy/local/init.sh          # CA, certificates, random secrets, .env; never overwrites
ci/build.sh                   # our images, only on this computer
docker compose -f deploy/local/compose.yml up -d   # with "--profile sandbox" also the runner
deploy/local/create-user.sh TEST-user-1   # creates a login with a random password
```

- `create-user.sh` shows the password once. It writes it to no file and no log, and gives it to Keycloak through the standard input. The first login sets up the second factor.
- When no login was made, the script says so. It names the request (`token` or `user`), the status and the error key of Keycloak, or how many bytes of the user arrived. It never names a part of the user. It takes another random password only when Keycloak refuses one with `invalidPasswordBlacklistedMessage`, at most three in all (section 11).

- `init.sh` makes random passwords in `deploy/local/secrets/` (file mode 600, folder in `.gitignore`). There is no default password in the repository. Windows has no such modes: the repository must be in a folder that only its user can read.
- `.env.example` lists all names without values. `:?` stops the start when a value is missing.
- One host name inside and outside: `id.localhost:8444` is the port on the host and the network name in the container network. So the issuer in the tokens is the same for browser and service. Some resolvers map each `*.localhost` name to the own machine. The Debian and Alpine base images do not (`ci/test-local-init.sh`); the other images are not verified. Fallback: the internal name `keycloak`, with a CA that permits it, and with `KC_HOSTNAME` fixed and `KC_HOSTNAME_BACKCHANNEL_DYNAMIC=true`, as code-spire does.
- Password apps that fill in the vault code on `app.localhost`: no result yet (spike 1, [record](../spikes/spike-1-vault-code.md)). Fallback `localhost` (README 13.3).

### 10.3 UI development

`npm run dev` in `ui/` serves with Vite on `https://app.localhost:5173` and forwards `/api` to `web`. The origin is then different, so this address must be in `docvault.public-origin` of the local stack. Vite needs a looser CSP. So browser tests always run against the `web` image.

---

## 11. Keycloak realm

File: `deploy/keycloak/realm-docvault.json`. One template for all stages. It holds placeholders, no user and no secret. On the local stack, the container of Keycloak fills the placeholders at its start (section 10.1); for other stages a person or the chart job does it. Test T-ARC-19 checks the file. `ci/test-keycloak-realm.sh` loads it into a real Keycloak, compares each setting and tries the login.

| Placeholder | Value | From |
|---|---|---|
| `@PUBLIC_HOST_PORT@` | Address of the app without `https://` | `DOCVAULT_PUBLIC_HOST_PORT` |
| `@BRAND_NAME@` | Name of the app, max 60 letters, without `" \ < > & { } $ @` or a control character. The chart has the same rule for `brand.name` | `DOCVAULT_BRAND_NAME`, the same setting as for `vault-service`. If it is missing, the pages show "App", and the script says so |
| `@OIDC_WEB@`, `@OIDC_RUNNER@`, `@OIDC_ACCOUNTS@` | Secret of the client, 32 or more letters, digits, `-` or `_` | The secret files `oidc_web`, `oidc_runner`, `oidc_accounts` |

- The script is `deploy/ops/keycloak-realm.sh`. It writes `realm-docvault.json` with the mode 600 into the folder `DOCVAULT_REALM_DIR`. The filled file holds the three secrets, so only Keycloak gets it. A wrong value or an unknown placeholder stops the script, and no file is written.
- Keycloak loads the file at its start (`--import-realm`), but only when it has no realm `docvault`. A later change of the template does not reach a realm that exists.
- The password rule needs `deploy/keycloak/refused-passwords.txt` in the folder `data/password-blacklists` of Keycloak. Keycloak reads the list into a filter. The filter never misses a word of the list, but it also refuses a few passwords that are not in it. Measured in CI with this list and 20 million random passwords: about 1 of 1800. With the setting `false-positive-probability` at 10^-12 it was still about 1 of 22 000, so this setting is not the repair.

### 11.1 Clients

| Client | Type | Use | Settings |
|---|---|---|---|
| `docvault-web` | confidential, code flow, PKCE S256 required | Login of people | Redirect URI exactly `https://<app host>/api/auth/callback`; return after logout exactly `https://<app host>/`; back-channel logout URL `https://<app host>/api/auth/backchannel-logout` with `sid` required; no password grant, no implicit flow |
| `docvault-runner` | confidential, service account only | `/internal` | Role `sandbox-runner`, audience `docvault-internal`, token life 5 min |
| `docvault-accounts` | confidential, service account only | Delete a Keycloak user (architecture.md 4.13, step 4) | No role. One permission of the realm: `manage` for all users, only for tokens of this client. The scope `kc-admin-api`, and no other client has it |

- `docvault-runner` gets its role from a fixed entry of the client ("hardcoded role"), not from its user in Keycloak. So the template needs no user.
- The token of a client holds only the roles that its entry in the template names. No client can ask for an offline token: it would live longer than the login.
- The admin API of Keycloak takes only a token with the scope `kc-admin-api` (since 26.8.2). Keycloak makes this scope in each realm and gives it to its own clients. A realm that is older than 26.8.2 does not give it to `docvault-accounts`: there an operator adds it once ([runbook R10](../runbooks/R10-update.md)). `ci/test-keycloak-update.sh` does this step. Without it, Keycloak answers 401.
- Keycloak makes some clients itself in each realm. `account` is in the template without a login and without rights, so users have no account page: the operator resets a login. `admin-cli` has the password grant by default, so the realm refuses this grant for all clients.

**The right of `docvault-accounts`.** Measured with Keycloak 26.8.4 (`ci/accounts-right-cases.sh`):

- Each role of Keycloak was tried alone, as the role of the account of a client. Since 26.7.1 the admin API ignores a role that is only in the token. Only `manage-users` and `realm-admin` can delete a user. `realm-admin` is a role made of all others, so it holds `manage-users` too: a client with all its other parts cannot delete a user. The test names both, so a new role with this right is red. The accounts of `docvault-accounts` and `docvault-runner` have no role of the admin API. `manage-users` also reads all users and can make a user an operator. So the client does not have it.
- The realm has `adminPermissionsEnabled`. The client `admin-permissions`, which Keycloak makes itself, holds the permission `manage` for the type `Users` and gives it only to `docvault-accounts`. Nobody gets a token of `admin-permissions`, because it has no secret. The template holds only its permissions.
- This client can delete, make and block a user, set a password, end the logins of a user, and end the wait after wrong passwords. It cannot list, count or read users, give a role, act as a user, or read the realm, its clients or its events.
- Keycloak cannot separate the deletion from a new password. A second permission that refuses `reset-password` for all users also stops the deletion, and the test request below then gives 403 too. For one single user it stops only the new password: this user can still be deleted. The test has both.
- After the deletion, Keycloak answers 403 for this ID, not 404, because the client must not learn which IDs exist. The role `query-users` would give 404, but as a fixed entry of the client it also lists all users (same measurement, with Keycloak 26.7.0). So after a 403 or 404 the service sends a **test request** with the same ID: `DELETE /admin/realms/docvault/attack-detection/brute-force/users/<sub>`. It ends the wait after wrong passwords of this user and deletes nobody.
- What Keycloak 26.8.4 answers to the test request ([run](https://github.com/artyomsv/scrivener/actions/runs/53195246256)):

  | The user | The right of the client | Deletion | Test request |
  |---|---|---|---|
  | is gone | there | 403 | 204 |
  | is there | there | 204 | 204 |
  | is there, or is gone | missing | 403 (not sent for the one who is gone) | 403 |
  | is there | a second permission refuses `manage` for this user | 403 | 403 |
  | is there, or is gone | a client without the scope `kc-admin-api` (`docvault-runner`) | 401 (not sent for the one who is gone) | 401 |

- So 204 says **only** that the right for this user is there now, and that nothing blocks the method `DELETE`. It does not say that the user is gone: the right can have come back after the first deletion was refused. So the service sends the deletion a second time, and that answer decides (next paragraph). The test request before this one was `POST /users` with `{}`. It gave 400 also behind a proxy that blocks only `DELETE`, and for a user whom a second permission protects.

**How the service deletes a login.** Only the step `LOGIN` of an account deletion (part 02, section 14.2) does it, with the `sub` of its task. No request can name a user. The service takes a new token for each deletion, trusts only the CA of `docvault.login.ca`, and follows no redirect. Each question has a limit of 10 seconds (T). The paths for users are at the same server as `docvault.login.url`, below `/admin/realms/`. Only two answers mean "gone": 204, and 403 or 404 when the test request then gives 204 **and a second deletion gives 204, 403 or 404 again**. Without the second one, a right that somebody gives back between the two questions would make a login "gone" that is still there. Each other answer makes the task wait, with one of the codes below. There are cases where these answers come and the login is still there: see "Three cases stay open" after the table.

| Code | Meaning |
|---|---|
| `unreachable` | No answer in time, a status of 500 or more, or an answer of more than 64 KB (T) |
| `tls` | The certificate is not trusted, or it is for another host name |
| `secret_not_valid` | The file of `docvault.accounts.secret-file` is gone since the start, or holds no good secret now (start check 21). Nothing was sent. Repair the file: the next try reads it again |
| `client_refused` | The realm does not take the secret. So another realm at this address cannot say that a user is gone |
| `right_missing` | The client may not delete this user. Repair: the permission `manage` for all users of the realm, for `docvault-accounts`, and no second permission that refuses this one user. A proxy that blocks `/admin` or the method `DELETE` for the service gives the same answer: look at it first when the permission is there |
| `token_refused` | The realm gave a token, but the paths for users answer 401. Two reasons are known. The client has no scope `kc-admin-api`: Keycloak wants it since 26.8.2, and a realm that exists does not get it by itself (artyomsv/scrivener#1311). Repair: give it the scope (below). Or Keycloak sees another public address for these paths than the one in the token: then the scope is no help. Repair: `docvault.login.url` and `KC_HOSTNAME` of Keycloak must name the same address |
| `user_id_refused` | The `sub` has not the form of an ID of Keycloak. Nothing was sent |
| `other` | Any other answer |

Each try that does not say "gone" writes the line `account_login_not_deleted` (WARN) with the code as `failureCode`. It names no user. Today only an operator who reads the log sees it: the alarm is artyomsv/scrivener#638. What to do: [runbook R05, section 6](../runbooks/R05-deletion-late.md#6-the-log-has-account_login_not_deleted).

Three cases stay open. In each one the service says "gone" while the login of the person is still there, at this Keycloak or at the right one.

1. **Nothing between the service and Keycloak may block `DELETE` only below `/admin/realms/<realm>/users/`.** Such a filter answers 403 or 404 to both deletions and lets the test request through. Both numbers have the same effect. A filter for the whole method, or for all of `/admin`, gives `right_missing`. An operator looks at the way to Keycloak before the first deletion of an account, and after each change of it.
2. **The right goes, comes and goes again.** It is missing at the first deletion, is there at the test request, and is missing again at the second deletion, all within a few seconds. The same is true for a second permission that refuses this user. Nobody can rule this out with single questions, and it needs a person who changes the permissions at this moment.
3. **The address leads to the Keycloak of another stage with the same secret.** The login in the right one stays. So each stage has its own secret.

A new and empty Keycloak with the same realm and the same secret also says "gone" for each user. This is no open case, because it is true: the old login is only in the backup.

**The check of the scope.** A missing scope `kc-admin-api` stops each deletion of a login, and nobody would see it before the first one. So the class `AccountsScopeWatch` takes a token of `docvault-accounts` at the start and then once a day, and looks for the whole word `kc-admin-api` in the field `scope` of the answer. It is never a reason not to start, because nobody may be locked out of the own vault for a deletion that must wait.

| Line in the log (WARN) | Meaning | The operator |
|---|---|---|
| `accounts_scope_missing` | Keycloak gave a token, and the scope is not in it. No login can be deleted: each try gives `token_refused` | Gives the scope: [runbook R10, section 3](../runbooks/R10-update.md#3-the-log-has-accounts_scope_missing) |
| `accounts_scope_not_checked` with `failureCode` | There was no token, so **nobody knows the scope**. The code is one of the table above, for example `unreachable` while Keycloak is away | Does nothing for one line with `unreachable`: the service asks again after a day, or at its next start. Each other code needs the repair of the table above |

- A good answer writes no line. The line comes again each day until the scope is there.
- It is an own thread. The start and the requests of users never wait for it.
- It names no user and changes nothing in the realm. The token and the secret are in no line.
- While the flag `account-deletion` is off, it asks nothing. The first start with the flag on asks.
- No alarm rule looks at the two lines yet (artyomsv/scrivener#641).

A thief of the `docvault-accounts` secret who knows the ID of a user can delete this login, or take it over with a new password and an own second factor. This includes the login of an operator. He still cannot open a vault. This is written in the [risk list](../policies/README.md#risk-list).

### 11.2 Realm settings

| Setting | Value |
|---|---|
| Self-registration | off (FR-12) |
| Second factor | One-time code (TOTP) is a required action for each new user. The login flow requires it, also when somebody removed this action from a user. The first login sets it up. Later: login passkey, on the Keycloak host only |
| Password rule | min 12 characters, not the user name, not in `refused-passwords.txt` (T) |
| Brute-force protection | on, 10 failures, then a wait that grows from 1 to 15 min (T) |
| Require TLS | all requests |
| Access token | 5 min |
| Login session idle / max | 60 min / 10 h (T). The maximum must be equal to `docvault.session.login-max` (part 01). The vault has its own, shorter limits (L01, L02) |
| Refresh token | used once, then replaced |
| Scopes of `docvault-web` | Default: `acr`, `basic`, `profile`, `roles`. Optional: none. Both lists stand in the template, because Keycloak else takes those of the realm. The fresh login needs `acr` (part 01, section 12.2) |
| Realm roles | `operator`, `corpus-editor`, `sandbox-runner`. No default role with rights: the default role of Keycloak holds no other role. The template also names `offline_access` and `uma_authorization`, because Keycloak gives them to each user when they are missing |
| Login event log | kept 30 days (T). It holds user names and addresses, no vault data. It is only in the database: no login event goes to the log of the container. Two settings of section 16.4 keep the names of users out of this log |
| Languages | `de`, `en`. A language that the person has chosen at Keycloak comes first, then the one that the app names with `ui_locales` (part 01, section 12.1), then the browser, else `de`. The language of the app is not stored at Keycloak. Its own choice goes only into the cookie `KEYCLOAK_LOCALE`, and our theme hides it (section 11.3). The realm has no action `update_user_locale`, so Keycloak writes no language to a user. So the privacy page does not name it. Who shows this choice or adds this action also adds it to architecture.md 4.9 and to the page. `ci/test-keycloak-realm.sh` checks this |
| Open login | Keycloak keeps one row for each open login in its database (`offline_user_session`, feature `persistent-user-sessions`, on by default): ID of the user, network address, first and last use, browser, operating system and kind of device. The row goes with the logout or after the times above. Until then each dump takes it along (section 20.1). The privacy page names it, and `ci/test-keycloak-realm.sh` reads the row |
| Failed logins | Since 26.8, Keycloak keeps one row for each person with a wrong password or one-time code in its database (`login_failure`, feature `login-failures:v2`, on by default): ID of the user, number of tries, time and network address of the last one, and the end of a wait. Before, it was only in the memory. A good login sets the numbers and the time to zero and empties the address, and the next clean-up of Keycloak deletes the row. Without a good login, this is 12 hours after the last failure (`maxDeltaTimeSeconds`). The row also goes with the user. Until then each dump takes it along. The privacy page names it, and `ci/test-keycloak-realm.sh` reads the row |
| Second interface for users (SCIM) | off. Since 26.8 it is on by default for the server (before, it was a preview that was off), and each realm must switch it on. `ci/test-keycloak-realm.sh` checks that it is not there |
| Cookies of Keycloak | `KEYCLOAK_IDENTITY` and `AUTH_SESSION_ID` stay until the browser closes, `KEYCLOAK_SESSION` for 10 h. **The logout does not delete `AUTH_SESSION_ID`.** It holds an ID with a signature and opens nothing. Since Keycloak 26.8.2 it is mostly a new random ID. It is still the ID of the ended login when Keycloak holds another login page of this browser at the logout: the person opened the login page twice and logs out within one minute after the login, or left the page of a fresh login (part 01, section 12.1) before it expired. Before 26.8.2 it was the ID of the ended login. `KC_RESTART` can stay too, until the browser closes: when the person opened the login page twice, left the page of a fresh login, or logged in again without a password while the login at Keycloak was still open. It is encrypted and describes a login page: the client, the address to go back to and what the app sent with the request (read in the sources of 26.8.4). It opens nothing. The privacy page names both. `ci/test-keycloak-realm.sh` tries each of these ways, and `logout.spec.ts` reads the cookies after a logout. The app leaves only `q_post_logout`, a random value for 30 minutes |
| Email | not used in the MVP. The token of `docvault-web` holds none, because the client has no scope `email` |

The admin console is not reachable from the internet: in Kubernetes only by port-forward, on local Docker on `127.0.0.1`. The first admin account of Keycloak is a client and no person. In other stages it is deleted after the set-up.

**The Keycloak database is as important as the vault database.** The `sub` is the only link between a person and the vault. If the realm is made new, each user gets another `sub`, and no login finds its vault. So both databases are backed up in the same run (section 20).

### 11.3 Look of the login pages

The login pages have the look, the words and the name of the app. Else a careful person takes them for a false website. The theme is the folder `deploy/keycloak/theme/docvault`. It is only for login pages, and only the realm `docvault` uses it (`loginTheme`). The admin console keeps the look of Keycloak.

| Part | Rule |
|---|---|
| Base | The theme `keycloak.v2` of the image. All that we do not write comes from there, also each script |
| Colours, type, space | `tokens.css` is a copy of `design/brand/tokens.css`. The font and the mark are copies too. Light or dark follows the system |
| Name | `displayName` of the realm, from `DOCVAULT_BRAND_NAME`. The title of the page, its head and the authenticator app of the user show it. The code name is on no page |
| Words | `messages_de.properties` and `messages_en.properties` with the same keys. The three texts for a wrong password are equal, and the three for a wrong one-time code too. A locked login gets the same text as a wrong password, so the text does not tell it. Keycloak answers faster for a locked login; we cannot change this. The set-up of the second factor names apps for one-time codes and says: do not take the app that holds your password (FR-11) |
| Language | The app names it (section 11.2). The theme hides the language switch of Keycloak |
| Own page | Only `login-config-totp.ftl`, the set-up of the second factor. It is written new, because the page of Keycloak gives its two fields no name for a screen reader |
| Changed copy | Only `field.ftl`, with one other line. After the password, the page shows the user name in a field, and the label of Keycloak does not name this field |
| Never | A file from another address, an own script, a switch that turns off the escaping of a value, a header `<#ftl …>`, a change of the CSP of Keycloak |

- T-ARC-45 checks each text file of the theme. Only a file that is equal to its original in the repository is free. `ci/test-keycloak-realm.sh` checks them in the real Keycloak: languages, name, files and CSP.
- **An update of Keycloak.** Its first start changes the database, and an older Keycloak cannot use this database any more. So make a backup first: the only way back is a restore. The same script has the SHA-256 hash of the page that ours replaces. A new hash is red. Then a person reads the change, takes it over into our page if it is needed, and writes the new hash. For `field.ftl` it takes our one change back and compares the whole file. The browser tests show the other pages.
- `start.sh` copies the theme at each start. The setting `loginTheme` and the name are read only when the realm is made. **So a realm that exists does not get the new look by itself.** It keeps the old one and works as before.
- **To switch the look on in a realm that exists,** the operator uses the admin console, realm `docvault`: Realm settings > Themes > Login theme: `docvault`, and Realm settings > General > Display name: the name of the app. No restart is needed, and no user or login is lost. `ci/test-keycloak-realm.sh` changes the theme in this way through the admin API. A Keycloak that does not start with our `start.sh` first needs the folder `docvault` of the theme in its folder `themes`. A local stack has no account for the console, so there a person makes the stack new (`deploy/local/README.md`).
- A person who chose a theme in the app can see the other one on the login pages, because Keycloak knows only the system.

---

## 12. Configuration and secrets

### 12.1 Files

- Defaults of limits: `application.yml` of each service, with the key names of README 13 and 14.
- One example file per stage. The real values of the stages `owner` and production are **not** in the repository, because it is public: host names and addresses stay private.
- `application.yml` has blocks for `%test` only. There is no `%dev` block that weakens security.
- Quarkus profile in all images: `prod`.

Feature flags for unfinished work (D19): `docvault.features.<name>`, default `false`. The UI gets the list from `/api/public-config`. A flag hides a function; it never replaces a security check. A flag is removed in the pull request that finishes the feature; Test T-ARC-20 fails for a flag that is 90 days old (T).

- The only list is `docvault.service.ops.Features`. Each entry has a name, the day on which it was added, and a reason.
- `delete-object-garbage` lets `ObjectPurge` delete objects without a row (02, section 12.3). It has no page. Do not turn it on before the conditions of runbook R05, section 2, are true.
- No file of the product or of the deployment turns a flag on. A stage can do it in its own configuration.
- A name that is not in the list stops the start with `feature_unknown`. In a file, only the exact name counts: `docvault.features.a.b` is not the flag `a-b`. The environment writes `DOCVAULT_FEATURES_A_B`. So a spelling mistake, or an old flag, is seen at once. The pull request that removes a flag therefore has a changelog fragment with `upgrade: config`: the operator takes the name out of the configuration before the update. The rule began with `export` (05, section 18). Its fragment also names `setup-steps` and `unlock-page`, which were removed earlier without this word.
- **`key-change`** lets a person with an `ACTIVE` vault replace the vault code or the recovery key (01, section 16.1).
  - **Off (now):** the test of such a new method gives `state_conflict` and changes nothing. A key change that has started already still goes to its end.
  - **On:** the vault gets a new vault key, and the old code opens it no more. `KeyChangeRun` gives all data keys the new vault key while the vault is open, and then deletes the old one. If it cannot end, it stops: the vault works, the old vault key stays, and the operator uses runbook [R11](../runbooks/R11-key-change-stopped.md). No page shows the progress yet. Today a person cannot begin it, because no route adds the new method to an `ACTIVE` vault yet (artyomsv/scrivener#290).
  - **It goes** with the pull request that shows the progress of the change to the user (`GET /api/vault/key-change`), but not before artyomsv/scrivener#290.
- Some flags start something that does not last yet. The set `ONLY_IN_TESTS` of the same class names them, now only `account-deletion`: a deletion goes to its end (02, section 14.2), and P27 can ask for it and cancel it. After a restore the service deletes such an account again (section 21). But nobody has tried this with a whole restore and a real Keycloak yet (artyomsv/scrivener#327). No stage with real users may turn such a flag on. So a finished program with the flag on does not start (`feature_not_ready`), and only a test of Quarkus does. There the flag opens nothing else: the login, the check and the rights stay the same. The pull request that ends this point takes the flag out of the set. Until then, P27 says that the app cannot delete an account yet (08, section 12).

### 12.2 Secrets

| Secret | Used by | Change |
|---|---|---|
| Password `docvault_migrate` | `migrate`. `db-init` sets it, as all passwords of roles. Never `vault-service` | with each new host |
| Password of the superuser of PostgreSQL | `postgres` at its first start, and `db-init` | with each new host |
| Password of the database role `keycloak` | Keycloak | yearly |
| Passwords `docvault_app`, `docvault_worker` | `vault-service` | yearly, or at once after a leak |
| Password `docvault_logclean` | clean-up job | yearly |
| Passwords `docvault_backup`, `keycloak_backup` | backup job | yearly |
| S3 key "app": read, write and list in the buckets `vault`, `corpus`, `control`. It cannot make, delete or change a bucket | `vault-service` | yearly |
| S3 key "admin": makes the buckets. Only in the local stack and with the bundled services of the chart | `db-init` | with each new host |
| S3 key "backup_read": read and list in the buckets `vault`, `corpus`, `control`. It cannot write or delete there | backup job | yearly |
| S3 key "backup": read, write and list at the backup place and at the place of the copied delete list. It has no right on the live buckets. Two keys, because the backup place is another account | backup job | yearly |
| S3 key "backup_status": read and write `ops/backup-status.json` in the bucket `control`, and nothing else. An own key, so that the backup job can change no delete list and no object | backup job | yearly |
| Client secrets `docvault-web`, `docvault-accounts` | `vault-service` | yearly |
| Client secret `docvault-runner` | runner | yearly |
| Client secret `docvault-setup`, the first admin account of Keycloak | Keycloak at its first start, and `create-user.sh` | deleted after the set-up; the local stack keeps it (section 11.2) |
| AI provider key | gateway of unit B. Kubernetes: Secret `ai-<providerId>` in the sandbox namespace, which the runner cannot read. Docker: the runner hands it over (part 04) | every 90 days (T) |
| Corpus signing key | `vault-service` | when needed; old public keys stay for checking |
| Private keys of certificates | each service | automatic |
| Public backup key (`age` recipient) | backup job | not secret |
| Private backup key | **nobody on the server.** Two offline copies, owner only | when needed; old key stays until old backups are gone |

Rules:

1. A secret is a mounted file (`/run/secrets/<name>`), not an environment variable, where the software permits it. Process lists and crash reports show environment variables.
2. No secret here can open a vault. The stolen copy test (part 10, section 7) uses **all** of them.
3. The chart names existing Secrets. It never makes a secret value and has no field for one.
4. Kubernetes stores Secrets readable in etcd by default. The cluster needs encryption at rest for Secrets (k3s: `--secrets-encryption`); the runbook checks it.
5. After a leak: runbook R06.

**Corpus signing key.** One file with both halves, private key first:

```bash
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out private.pem
openssl pkey -in private.pem -pubout -out public.pem
cat private.pem public.pem    # the content of the secret corpus_signing_key
```

To change the key: make a new pair, add the old `public.pem` to `docvault.corpus.old-public-keys`, and delete the old private key. A file of an old key that holds a private key stops the start. After a leak of the private key, its public key must not stay in this list: whoever has the key can sign with it.

---

## 13. Start-up checks

Class `docvault.service.ops.StartupChecks`. Each check is a pure function with a unit test. A failed check stops the service with one fixed code in the log.

| No. | Check | Code |
|---|---|---|
| 1 | `docvault.public-origin` is `https` and has only a host and a port | `origin_not_valid` |
| 2 | The login cookie is forced to `Secure`; the list of trusted proxies is set and has no `/0` range | `proxy_not_valid` |
| 3 | `docvault_app` and `docvault_worker` own no table, are no superuser, have no BYPASSRLS, are no member of `docvault_migrate` | `role_too_strong` |
| 4 | Every table with access V or U (README 7) has row-level security ENABLED and FORCED | `rls_missing` |
| 5 | The schema of the database is the one of this build, or a newer one on which this build still works | `schema_mismatch` |
| 6 | No other instance holds the instance lock (below) | `second_instance`. It does not stop the start: the service waits and is not ready |
| 7 | Real Java options: no debug port, agent, heap dump, flight recording | `java_option_refused` |
| 8 | `/tmp` is a memory file system; the root file system is not writable | `disk_writable` |
| 9 | No swap for this process: cgroup swap limit is 0 or the host has none | `swap_active` |
| 10 | No core dump: the limit is 1, or the core pattern of the host drops dumps. The limit 0 is enough only if the core pattern does not start with `\|`. No limit helps if it starts with `@` | `core_dump_active` |
| 11 | Log level is not below INFO | `log_level_refused` |
| 12 | Only in a restored database: a person has confirmed the delete list, and the records on it are deleted again (below) | The codes of 02, section 14.3, in the line `after_restore_waits`. They do not stop the start: the service waits and is not ready |
| 13 | Enabled packs are found, and their IDs and answer schemas are valid (below) | `pack_not_valid` |
| 14 | Each name under `docvault.features` is in the list of flags (section 12.1) | `feature_unknown` |
| 15 | The access log of Quarkus is off. It can write real paths into a file, past the log handler (section 16.3) | `access_log_refused` |
| 16 | The file of `docvault.corpus.signing-key` holds one key pair for P-256, and each file of `docvault.corpus.old-public-keys` holds one public key ([06, section 16.4](06-ai-analyst.md#164-signature)) | `corpus_key_not_valid` |
| 17 | `docvault.storage.*` is complete: no value is missing (only `ca` may be), the address of S3 is `https`, the buckets `vault` and `control` have different names, the files of the CA and of the key are there and not empty | `storage_config_not_valid` |
| 18 | `docvault.upload.unfinished` (L18) is at least two times the longest write to S3 (30 min, part 05, section 4) | `upload_limit_not_valid` |
| 19 | No flag is on that is only for tests (section 12.1) | `feature_not_ready` |
| 20 | `docvault.retention.deletion-wait` (L07) is missing or a time of at least 1 day. A shorter one, an empty value and a text that is no time are refused. A fresh login alone can plan a deletion, and the person needs time to cancel it | `deletion_wait_not_valid` |
| 21 | The file of `docvault.accounts.secret-file` holds the secret of the client `docvault-accounts` (section 11.1): 32 or more characters, no space. Else nobody sees the fault before the first deletion of an account waits for its end | `accounts_secret_not_valid` |
| 22 | `docvault.login.url` is `https` and is the address of a realm: it ends with `/realms/<name>`, without a slash after it. The host and the port (1 to 65535) are ones that the service can call, and no part of the path is `.` or `..`. The service sends the secrets of its clients to this address | `login_address_not_valid` |

The log line is `start_refused` with the code in `failureCode`. A command that is not `migrate`, `mark-storage`, `release-garbage` or `confirm-delete-list` also gives it, with the code `command_unknown`. Two more codes come from the two pools (02, section 2):

| Code | Meaning |
|---|---|
| `database_config_not_valid` | An address has a wrong form, or the file of a CA or a password is missing |
| `database_refused` | No answer: address, certificate, password or server. `errorClass` has the class of the cause |

- The first fault stops the start, so our log has one line with one code. Quarkus then writes its own lines about the failed start. They repeat the code and show places in the code, no value. Order: first the checks of the process and its configuration, then the database. Check 5 runs before check 4, because an empty database has no table to look at. Check 6 is the last one.
- **Check 1** wants the spelling of a browser: lower case, no slash at the end, no port 443. The header `Origin` is compared with it byte by byte.
- **Check 2** reads `quarkus.http.proxy.trusted-proxies`: addresses, ranges or host names. As soon as there is a key of `quarkus.oidc`, `quarkus.oidc.authentication.cookie-force-secure` must be `true`.
- **Checks 3 and 4** ask the catalogue of PostgreSQL, not a list in the code. All tables with access V or U are in the schemas `vault`, `session` and `audit`, and these have no other table. So a new table is checked at once.
- **Check 5:** the number of the build is in `docvault.service.db.StartState`. A test fails when a new migration does not change it. On a newer schema the build starts only if its number is not below the one of `ops.oldest_app_schema()` (part 02, section 15). An older schema, a database without migrations or without this function, and a number that nobody can read give `schema_mismatch`.
- **Check 7** refuses each option that starts with `-agentlib:`, `-agentpath:`, `-javaagent:`, `-Xrun`, `-XX:StartFlightRecording`, `-XX:+FlightRecorder`, `-XX:+HeapDump` or `-Dcom.sun.management.`. It reads the arguments of the running process, the variables `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS` and `_JAVA_OPTIONS`, and asks the Java machine if a heap dump is on.
- **Check 11** reads the root level and the level of each category.
- **Check 13** looks at each pack in `docvault.packs.enabled`:
  - The pack is on the class path exactly once. A pack that is there but not enabled is not used. The list can be empty only if no pack is there. So a forgotten key does not start a service that knows no paper.
  - The pack ID has letters, digits and single hyphens. Each ID of a document type or field is the pack ID and one or more parts of `.` and `lower_snake`. No document type and no field is there twice. A type and a field may have the same ID.
  - A document type names only fields of its pack, and its duplicate fields are some of its own fields.
  - Each answer schema has the portable form (06, section 8.1).
  - IDs that depend on a year or on the facts of a user are not known at the start. T-PAC-01 and rule 5 of README 16 look at them.

- **Check 17** sends nothing. One bucket for both would put the delete list into the backup of the files, and a restore could then bring deleted records back. The secret half of the key comes only from the file of `docvault.storage.secret-file`: there is no other key for it, and no line of the log repeats a value. Without `docvault.storage.ca` the public CAs of the image count (05, section 4). A file of a CA without a certificate is a fault. **S3 may be away at the start:** then the service starts, is not ready, and says it in the log (section 14.3).
- **Check 18:** `ObjectPurge` deletes a write that is older than L18 (part 02, section 12.3). With a shorter time it would delete an upload that still runs. The default of 1 hour is exactly at the limit and is good.
- **Checks 8 to 10** read what the kernel says about this process. What cannot be read is refused.
  - They are warnings (`start_warned` with the same code) in a test of Quarkus and errors in each image. The build fixes this mode in the program. So `QUARKUS_PROFILE=test` changes nothing in an image.
  - Check 8 reads `/proc/self/mountinfo`. The root needs the option `ro`, and `/tmp` needs its own mount of the type `tmpfs`.
  - Check 9 reads `memory.swap.max` of its own cgroup, version 2, and `SwapTotal` of the host. With the old cgroup version 1 only a host without swap is good.
  - Check 10 reads `/proc/self/limits` and the core pattern of the host. The soft and the hard limit must both be 1, or both 0. Only a pattern that starts `/bin/false` or `/bin/true` (also below `/usr`) drops dumps.
  - **A core pattern that starts with `@` is refused with each limit.** Since Linux 6.16 the kernel can give a dump to a socket of the host, and then it does not look at the limit, also not at 1 (read in `fs/coredump.c`, not tried).
- **Check 10 also protects the keys in `vault-service`.** If the core pattern starts with `|`, the kernel gives the dump to a program of the host and ignores the limit 0. In the trial, page content of a crashed Python worker was then on the host disk ([run](https://github.com/artyomsv/scrivener/actions/runs/51500228295)). A dump of `vault-service` would hold keys. The crash of a Java process was not tested. The option `-XX:-CreateCoredumpOnCrash` stays, but it is no proof.
- Locally, Compose sets the limit 1. A pod has no field for it: the first process of the container sets it (part 04, section 16.2; not verified, E02-13).
- **Check 12** deletes by the delete list only after a restore, and only after the yes of a person (02, section 14.3). `after-restore.sql` sets a mark, and nobody starts the service without this script (section 21), so nobody can forget it. An earlier version of this page wanted the check at every start. But at a normal start an entry whose target is still there can only be a false one, and it would delete a record for ever, also at night.
  - Without the mark the service asks the database once, and S3 for nothing more. It starts as always.
  - With the mark `DeletionRun` first makes the tasks, or it says why not. Until then it and `ObjectPurge` delete nothing. The ready path says no until the tasks are done. The live path stays green, so nothing starts the service again.
  - S3, a busy vault or a person can need time. The service asks again each minute, and the log has one line for each change of the reason.
  - A false entry has no effect at a normal start. `DeleteListWatch` looks for it once a day and raises an alarm (02, section 14.3).
- **Instance lock:** `vault-service` takes a PostgreSQL advisory lock on one own connection and keeps it (TD3 and README 3.3: one instance). If this connection breaks, the service is "not ready", drops all open vaults, and tries again. Two pods can exist for a short time when a node fails; only one of them works.
  - A second instance starts, answers on the live path and waits without an end. It asks again every 5 s (T). The log has one line `instance_lock_waits` with `second_instance`, or with `database_refused` if the database gives no answer. Then `instance_lock_taken` follows.
  - The holder also asks every 5 s and waits max 5 s for the answer. So it sees a silent break after max 10 s. PostgreSQL gives up the connection of a dead computer after about 25 s (T), so the old instance stops before a new one starts.
  - A break gives `instance_lock_lost`. First the service is not ready, then it drops the vaults, and only after that it can take the lock again. Who holds open vaults observes the event `InstanceLockLost`. Who opens a vault asks `InstanceGuard.isHeld()` after the vault is in the list.
  - The lock uses the role `docvault_worker`. It needs a direct connection to PostgreSQL: a proxy that shares connections between clients breaks it.
- `sandbox-runner` has own checks: Docker Engine is 28 or newer, network rules are enforced, the runtime class exists, no forbidden rights (part 04).

---

## 14. Helm chart

One chart, `deploy/helm/docvault`. No kustomize and no rendered files in Git.

### 14.1 Namespaces

| Namespace | Content | Pod Security level |
|---|---|---|
| `<release>` | `web`, `vault-service`, `sandbox-runner`, clean-up and backup jobs | `restricted` |
| `<release>-data` | PostgreSQL, SeaweedFS, Keycloak, `db-init`, only with `bundled.enabled: true` | `restricted` |
| `<release>-sandbox` | Units, signature job | `restricted` |

- `<release>` is the name of the Helm release. The chart makes the three namespaces, each with the policy `default-deny`, so they must not exist before. Helm keeps its own record in the namespace of `--namespace`, which must be another one.
- `helm uninstall` keeps the namespaces (`helm.sh/resource-policy: keep`), because one of them can hold the data.

The stages `test` and `owner` are two releases with own namespaces, databases, buckets and secrets (architecture.md 4.10).

### 14.2 Workloads

| Workload | Kind | Replicas | Memory limit (T) | Notes |
|---|---|---|---|---|
| `web` | Deployment | 1; more is possible | 128 MiB | Config from the chart, certificate from cert-manager |
| `vault-service` | Deployment, strategy `Recreate` | **always 1**; the chart refuses another number | 4 GiB, request = limit | Init container `migrate`. `terminationGracePeriodSeconds: 60` for `IndexSave` |
| `sandbox-runner` | Deployment, `Recreate` | 1 | 512 MiB | Only pod with an API token, until `vault-service` gets one at the gate step (14.5) |
| `postgres`, `s3` | StatefulSet | 1 | 1 GiB each | Bundled only |
| `keycloak` | StatefulSet | 1 | 1.5 GiB, as in the local stack | Bundled only. Normal start mode |
| `db-init` | Job, a new one for each `helm upgrade` | - | 128 MiB | Bundled only. The script of section 10.1; it can run again |
| `backup`, `backup-request` | CronJobs: 01:30 UTC, and at minute 15 and 45 of each hour (T) | - | 512 MiB each | `/ops/backup.sh`, and with the word `request`. Section 20 |
| `log-clean` | CronJob, 02:30 UTC | - | 128 MiB | `/ops/log-clean.sh` as the role `docvault_logclean`, L70 (section 10.1) |
| `signature-update` | CronJob, every 24 h | - | 4 GiB (T) | In the sandbox namespace |
| `access-log-copy` | CronJob, daily | - | 256 MiB | From the gate step, bucket `audit` with object lock |

**Migration in an init container.** Only this container has the password of `docvault_migrate`. `Recreate` guarantees that the old pod is gone before the migration starts. A Helm hook would run while the old version still works.

**Values.** `values.schema.json` is the list of all values and says which ones a stage must give. It stops the render for an unknown name, for an image without a digest or with a tag, and for another number of replicas of `vault-service`. `examples/production.yaml` shows the values of a stage without a real name.

**Release.** The value `release` is the content of `release.json` (part 11, section 11.2), without a change: `jq '{release: .}' release.json` makes a file with values. The chart takes from it the digest of each of our images, the version and the commit. The version is in the ConfigMap `release`, which `vault-service` mounts as a folder. The commit is on each object: 12 characters as the label `docvault/commit`, the full ID as the annotation with the same name. It is never on a pod, because then each release would restart all pods.

**Copies of the images.** Our images are public, so a stage needs nothing more. With copies in another registry, `registry.address` takes the place of the first part of each repository (`ghcr.io`, `docker.io`, `quay.io`), and the digest stays. `registry.pullSecret` is the name of a Secret for them. It must exist in each namespace that has pods.

**Bundled services.** `bundled.enabled: true` starts PostgreSQL, SeaweedFS and Keycloak in `<release>-data`, all three together. This is only for a test cluster: nobody saves their data. `examples/test-cluster.yaml` shows the values.

- They have the images, options and scripts of the local stack (section 10.1). `ci/test-chart.sh` compares them. An init container without a secret copies the shared files from `ops-tools`.
- All their secrets are in one Secret, `secrets.bundled`, in `<release>-data`. Its keys are the file names of `deploy/local/secrets`. Each pod mounts only its own.
- PostgreSQL and SeaweedFS have a volume of 10 GiB (T). `helm uninstall` keeps it.
- The certificates have the names `postgres`, `s3` and `keycloak` with `.<release>-data.svc.<clusterDomain>`. `database.host` and `login.url` have these names. For a browser, a stage gives `login.url` a real name that pods also find. The realm is `docvault`.

**Jobs of each day.** `backup`, `backup-request` and `log-clean` run in `ops-tools` with the commands of the local stack (section 10.1).

- **No two backups at the same time.** `backup.sh` has no lock. `concurrencyPolicy: Forbid` keeps a job from running beside itself. For the two jobs, and for one that a person starts by hand from a CronJob, each backup pod has a rule against each other backup pod (`podAntiAffinity`). Its place is the node label `kubernetes.io/os`, which all nodes share. So the cluster takes one backup pod at a time, and the next one waits. This needs no API token. `ci/test-cluster.sh` starts both at once.
- **Time limits (T).** The daily backup ends after 12 h, the one on request after 6 h, `log-clean` after 1 h, the time of waiting included. A job that hangs therefore does not stop the next ones for ever. A daily start that was missed is made up within 12 h.
- **A failed daily run has its own sign.** The daily jobs try two times again, then the job stays as failed; the last three are kept. The status file has the entry `daily_run`, which an extra dump does not renew (section 20.2).
- A stage gives `storage` (the live S3 storage), `backup` (the backup place), and the names of the Secrets. The key IDs are plain values, the secrets of the keys are not. The public key of `age` is in a Secret too, because the chart makes no other place for a file. `secrets.storageCa` is only for storages without a public certificate, and holds the CAs of both. `vault-service` gets it too.
- `vault-service` gets the endpoint, the region, the buckets `vault` and `control`, `storage.appKeyId` and the Secret `secrets.storageApp`, as `docvault.storage.*`. No other pod gets this Secret, and `vault-service` gets no backup key.
- With `bundled.enabled`, the backup lies in the bundled storage. This is only a trial of the job.

**Login.** A stage gives `login.url`, the address of the realm, and the names of two Secrets: `secrets.loginCa` with the CA of Keycloak and `secrets.loginClient` with the secret of the client `docvault-web`. Only the container `vault-service` gets them, as `docvault.login.*` (part 01, section 12). It also gets `secrets.accountsClient` with the secret of the client `docvault-accounts`, as `docvault.accounts.secret-file` (section 11.1).

**Way in.** The chart makes no Ingress. A stage passes TLS through to the Service `web`, and names in `ingress.namespaces` or `ingress.addressRanges` who may do this.

**Names between the services.** `web` and `vault-service` ask the name server without the search list, so the chart writes full names with `clusterDomain`. The certificate of `vault-service` has the name `vault-service.<release>.svc.<clusterDomain>`. The service `web-proxy` has no own address: its name gives the address of each pod of `web`, and `vault-service` trusts the headers only from there (section 13, check 2).

### 14.3 Settings of every pod

```yaml
automountServiceAccountToken: false        # true only for sandbox-runner; from the gate step also vault-service
enableServiceLinks: false
securityContext:
  runAsNonRoot: true
  runAsUser: <user of the image>           # runAsGroup has the same number. The images of PostgreSQL and SeaweedFS name no user
  fsGroup: <the same number>               # so the process can read its Secrets, which have the mode 0440
  seccompProfile: { type: RuntimeDefault }
containers:
  - image: <repository>@sha256:<digest>    # a tag alone is refused
    securityContext:
      allowPrivilegeEscalation: false
      readOnlyRootFilesystem: true
      capabilities: { drop: [ALL] }
    volumeMounts: [{ name: tmp, mountPath: /tmp }]
volumes:
  - { name: tmp, emptyDir: { medium: Memory, sizeLimit: 64Mi } }   # Keycloak: 128Mi
```

These are the settings of the common block in `deploy/local/compose.yml`. Two of them have no field in a pod: the core dump limit (section 13, check 10: the chart does not set it yet, E02-13, so until then the node must drop dumps) and the size of the container logs. Runbook R08 checks both on the node.

Probes of `vault-service` on port 9000 with HTTPS. `web` has only port 8443: its ready probe asks for the start page with the public host name, because `web` answers 421 to each other name, and its live probe opens the port. Each other path of port 9000 answers 404 (`ManagementPaths` in `vault-service`):

| Probe | Path | Checks |
|---|---|---|
| start | `/q/health/started` | Start-up checks done; max 5 min (T) |
| ready | `/q/health/ready` | PostgreSQL, S3, instance lock, and after a restore the end of check 12. **Not** Keycloak and not the AI provider: their failure must not stop reading of an open vault |
| live | `/q/health/live` | Process answers. Never the database or S3: their fault must not close all open vaults by a restart |

- The ready path never waits for S3. `vault-service` asks S3 for the marker of the bucket `vault` and of the bucket `control` (02, section 12.4). So it looks at the address, the certificate, the key and both buckets: without `control` no deletion can end. After each start it asks each bucket once for a version too. The key `app` needs the read and the list right in both (section 12.2). It asks at the start and then every 10 s (T), after a fault every 5 s, and the path reads the last answer. The chart takes the service away only after three red answers one after the other, 10 s apart. So one lost answer of S3 changes nothing.
- **When S3 is away, the service runs on.** It is not ready until S3 answers again. In Kubernetes no browser reaches the app in this time; open vaults stay open in memory, because the live path does not ask S3 and nothing starts the service again. The log has one line `storage_away` with the fault of S3 (05, section 4) in `failureCode`, a new one when the fault changes, and then `storage_back`. A bucket with a missing or foreign marker has the same lines with the code `wrong_bucket`: S3 answers then, but it is not our bucket.
- `DeletionRun` keeps its tasks while S3 is away and tries them again in the next round (02, section 14.1).

### 14.4 Virus signatures

The sandbox needs signatures that are max 7 days old (L40) and has no internet.

1. The job `signatures` (`deploy/signatures/signatures.sh`) runs daily, loads the files with `freshclam`, copies them into a new folder on the volume `clam-signatures`, checks the copies, moves the link `current`, and then writes the date file. It keeps two versions. If a load or a check fails, the link does not move and the old set stays. A reader uses the path with a slash at the end, `current/` (part 04, section 20.4).
   - `freshclam` has the setting `ScriptedUpdates no`. Then it loads whole `.cvd` files, and `sigtool` can check each of them.
   - The download folder of `freshclam` stays between the runs, so only new files are loaded. In the second run of the trial nothing was loaded again ([run](https://github.com/artyomsv/scrivener/actions/runs/51495349840)).
   - The check is `sigtool --info` for each file, with the answer "Verification OK". It refused a changed bit, also with a corrected MD5, and a changed date.
   - The date file `signatures-at` holds the date of `daily.cvd`, not of the youngest file (part 04, section 20.4).
   - A set is exactly `main.cvd`, `daily.cvd` and `bytecode.cvd`. All three change place together, as one set: the link names a folder and never a file. The job copies no other file. It refuses a link, a missing file, a file from the future, and a file that is older than the one in use.
   - **Rules of the servers** ([FAQ](https://docs.clamav.net/faq/faq-freshclam.html)): only `freshclam` or `cvdupdate` may ask them, not `curl` or `wget`, and max once an hour. The job asks once a day with one try, and after a fault again after 4 hours (T). It remembers this over a new start. `freshclam` names itself, because the servers refuse unknown programs. With each question it sends its version, the operating system, the type of the processor and a random ID ([source](https://github.com/Cisco-Talos/clamav/blob/clamav-1.4.7/libfreshclam/libfreshclam_internal.c), `create_curl_handle`), and for a file that it has, the date of this file. It makes the ID in its first run and keeps it in `freshclam.dat`. So the servers can see that two questions come from the same installation, and they see its internet address. They get no name, no user and nothing of a document. No setting sends less: for the servers of ClamAV, `freshclam` ignores `HTTPUserAgent`. Do not delete `freshclam.dat` for a new ID: it also remembers how long to wait after too many requests.
   - After the answer 429 (too many requests), `freshclam` ends with 0 and keeps its old files. So the exit code is no proof of new files; the age is.
   - The log has fixed codes only. `WARNING signatures_old` comes from 3 days on, `ERROR signatures_old` from 6 days on, so before the limit of 7 days. At 6 days the health check is red too.
   - One load has max 30 minutes (T). Then the log says `ERROR load_too_long`, and the old set stays.
   - The download folder has the mode 700, so no sandbox can read a file that is not checked yet. The lock of the job is also there: a sandbox could hold the lock of each file that it can read, also on a read-only mount.
   - In the local stack, Docker cannot limit `edge` to one address. The fixed address stands in `deploy/signatures/freshclam.conf`.
   - Not built yet: the runner that reads the date and mounts the volume, and the job in the chart.
2. Each unit A mounts the volume read-only.
3. The volume is `ReadWriteOnce` on a cluster with one node. With several nodes it needs a class that many nodes can read, or one volume per node. Decide this before D10.
4. The job has its own role `signatures` with its own network rule (DNS and public 443) and its own form in the admission policy (part 04, sections 17 and 18). Besides it, only gateways of unit B reach the internet.

### 14.5 Rights of the runner

One Role in the sandbox namespace, no ClusterRole. The table of rights is in part 04, section 16.4; the chart copies it exactly, and `ci/test-chart.sh` compares it. The runner refuses to work if it has more rights than that.

The chart also makes: the fixed service accounts `sandbox-work` and `sandbox-gateway` without rights, the fixed network policies of part 04, section 17.2, the resource quota with all keys set, and the Secret *name* `ai-<providerId>`.

From the gate step, `vault-service` gets the right to create `tokenreviews`, and the chart installs the admission policies (content: part 04, section 18). The runner has no right on admission policies.

### 14.6 Chart rules, checked by `ci/test-chart.sh`

The script renders the chart with the production example and with the values of the test cluster. Each rule has a case and a planted fault that breaks it and must be found. `ci/chart-rule-cases.sh` names the case of each rule, and the script is red when one is missing.

| Rule | Text | Not in the chart yet |
|---|---|---|
| 1 | Every image has a digest. Ours are those of `release.json` | |
| 2 | Every pod has the settings of 14.3 | |
| 3 | Default-deny exists in each namespace | |
| 4 | `vault-service` has one replica and `Recreate` | |
| 5 | Only the runner has an API token, and from the gate step `vault-service` for `tokenreviews` | The runner. Until then no pod has a token |
| 6 | The role of the runner is exactly the list of part 04, 16.4 | The runner. Until then no Role and no service account exists |
| 7 | The secret of `docvault_migrate` is only in the init container; the backup secrets only in the two backup jobs | |
| 8 | No secret value in the output: no Secret, no variable with a value from one, no password in an address | |
| 9 | No port 8444 or 9000 in an Ingress, load balancer or NodePort | |
| 10 | No `hostPath`, `hostNetwork`, `hostPID` | |
| 11 | A missing required value stops the render with a clear text | |
| 12 | `bundled.enabled` is false in the production example | |
| 13 | The sandbox namespace is not the release namespace | |
| 14 | The ingress passes TLS through. The chart itself makes no Ingress, no Gateway and no route | |
| 15 | Each object has a component label and the commit of the release | |
| 16 | A new version alone changes no pod. `vault-service` reads it from a mounted folder | |
| 17 | With `registry`, each image comes from there and each pod has the pull secret | |
| 18 | No object is a hook of Helm | |

### 14.7 Nodes

Runbook R08 checks each node: disks encrypted; swap off; core pattern drops dumps; clock in sync; `podPidsLimit` 512 or lower; Kubernetes 1.30 or newer; gVisor runtime class with its overlay set to `none` or `memory`; Kubernetes Secrets encrypted at rest; container logs rotated.

---

## 15. Network rules outside the sandbox

Default-deny for incoming and outgoing traffic in every namespace. Then only these paths. Rules inside a unit are in part 04.

| From | To | Port | Note |
|---|---|---|---|
| ingress or load balancer | `web` | 8443 | Only public path of the app |
| ingress or load balancer | `keycloak` | 8444 | |
| `web` | `vault-service` | 8443 | |
| `sandbox-runner` | `vault-service` | 8444 | |
| gateway pods (sandbox namespace) | `vault-service` | 8444 | |
| `vault-service` | `postgres` / `s3` / `keycloak` | 5432 / S3 port / 8444 | |
| `keycloak` | `postgres` | 5432 | |
| `keycloak` | `web` | 8443 | Back-channel logout |
| `db-init` | `postgres`, `s3` | 5432, S3 port | Bundled only |
| `sandbox-runner` | `keycloak`, Kubernetes API | 8444, API port | |
| `vault-service` | Kubernetes API | API port | Only from the gate step (TokenReview) |
| `backup` | `postgres`, `s3`, backup place | 5432, S3 port, 443 | |
| `log-clean`, `access-log-copy` | `postgres`; the copy also `s3` | 5432, S3 port | |
| `signature-update` | internet without private ranges | 443 | What `freshclam` sends: section 14.4 |
| gateway of unit B | AI provider | 443 | Part 04 |
| Prometheus | `vault-service`, `sandbox-runner` | 9000 | Only with `metrics.enabled` |
| each pod in the column "From" inside the cluster | cluster DNS | 53 | `postgres` and `s3` ask nobody, so they have no rule |

- **No rule lets `vault-service` reach the internet.**
- If the database, S3 or Keycloak is outside the cluster, the rule names its address range, not "any". The values are `addressRanges` of `database`, `login`, `storage` and `backup`; the chart refuses a range that is larger than /8 (IPv4) or /16 (IPv6). Only `vault-service` and the backup jobs reach `storage`.
- **A row comes into the chart together with its workload.** Today these are the rows with `web`, `vault-service`, `backup`, `log-clean`, `postgres`, `s3`, `keycloak` and `db-init` on both ends, the two rows from the ingress, and DNS. `ci/chart-paths.txt` holds them for the tests.
- A cluster DNS that asks other name servers is still a narrow way out for each pod that may use it. The rules cannot close it.
- Kubernetes never stops the traffic between a pod and its own node. On a cluster with one node, the rules may therefore not close the Kubernetes API. `vault-service` has no API token (section 14.3).
- Some network plugins open a new pod for a short time before the rules work. Services here do not start untrusted code, so this matters only for units; see part 04.
- Test: from a helper pod in each namespace, all forbidden targets are tried, and one permitted target must answer. Without the permitted target, a broken test looks like a safe network. `ci/test-cluster.sh` tries each pair before and after the rules.

---

## 16. Logs

### 16.1 Fields

One JSON object per line to standard output. **Only** these fields:

| Field | Type | Example |
|---|---|---|
| `ts` | time, UTC | `1970-01-01T00:00:00Z` |
| `level` | `INFO`, `WARN`, `ERROR` | |
| `service`, `version` | fixed text | `vault-service` |
| `event` | code from an enum | `job_ended` |
| `requestId`, `jobId`, `runnerId` | UUID | |
| `installationId`, `markerId` | UUID of this installation, and the one in the marker of a bucket, only with the event `storage_marker_seen` | |
| `bucket`, `marker`, `markerBucket`, `otherFiles` | role of a bucket, never its name, the state of its marker, the role in the marker, and the kind of a file of another bucket (02, section 12.4), only with the event `storage_marker_seen` | `vault`, `ours`, `vault`, `delete_list` |
| `entryId`, `targetType`, `withTarget`, `withoutTarget`, `listHash` | random name of a file of the delete list, what it deletes, how many entries have a target in this database and how many have none, and the SHA-256 of the list (02, section 14.3). Only with the events of the command `confirm-delete-list` and of `DeleteListWatch` (`delete_list_checked`, `delete_list_not_checked`, and `security_alarm` with `false_delete_entry`), and `targetType` with `after_restore_left_out` | |
| `methodId` | UUID of an unlock method, only with the events `method_content_damaged`, `old_key_missing` and `record_format_unknown` | |
| `periodId` | UUID of a year, only with the events `period_content_damaged`, `old_key_missing` and `record_format_unknown` | |
| `dataKeyId` | UUID of a data key that does not open, only during a key change, with the events `security_alarm` and `record_format_unknown`. The operator needs it for runbook R11 | |
| `step` | Part of a key change, only with the event `key_change_step_ended` (01, section 16.1) | `batch`, `round`, `look`, `end` |
| `recordType` | Table of a locked record, only with the events `security_alarm`, `record_moved`, `record_format_unknown`, `record_content_damaged` and `old_key_missing`. `record_content_damaged` and, for an upload or a document, `old_key_missing`: a request could not open so many records (`count`) of this type (03, section 10). `security_alarm`: a data key that does not open during a key change. `record_moved`: somebody put the record below another row in the database (02, section 10.1). The line has only the type, and no alarm rule looks at it before artyomsv/scrivener#641. `record_format_unknown`: a newer build wrote it, or somebody changed it. Part 02, section 10 asks for an alarm. For now it is only this line: sections 19.1 and 19.2 have no rule for it yet, and artyomsv/scrivener#641 adds it. The line has the ID of a method, a year or a data key. For another kind it has no ID, because the log names no vault and no document | `period` |
| `route` | template, never the real path | `/api/documents/{documentId}` |
| `method`, `status`, `durationMs` | | |
| `jobType`, `jobState`, `attempt`, `failureCode` | README 10. `failureCode` also holds the fixed codes of section 13, of `migrate` (02, section 15), of the release file (11, section 11.4), of the AI providers (06, section 3.4) and, with the events `deletion_run_failed`, `object_purge_failed`, `storage_away` and `storage_mark_failed`, the fault of S3 (05, section 4) or of `mark-storage` (02, section 12.4). With the events `object_garbage_stopped` and `object_garbage_release_failed` it holds the reason (02, section 12.3), with `after_restore_waits`, `delete_list_refused` and `delete_list_not_checked` the one of 02, section 14.3, and with `key_change_stopped` too (runbook R11). With the event `security_alarm` it holds the kind of the alarm (section 19.2), with `login_refused` the reason (section 16.2), and with `accounts_scope_not_checked` and `account_login_not_deleted` the reason of section 11.1. `deletion_run_failed` has this reason too when its first fault is such a login | |
| `commit` | first 12 characters of the commit ID, only in `service_started` of an image | `000000000000` |
| `logger` | name of the logger, only with the event `library`. `other` if it does not have the form of a class name | `io.quarkus` |
| `sqlState`, `constraint` | SQLSTATE and name of the constraint, only with the event `database_fault` | `23505` |
| `provider` | ID of an AI provider in the configuration, only with the events `ai_provider_off` and `ai_provider_warned` | `test-provider` |
| `packId`, `rule` | ID of a pack; number of a rule for packs (README, section 16). Only with the event `pack_answer_refused`. No `rule` if the pack ended with an exception | `test-pack`, `5` |
| `errorClass`, `errorAt` | class name; own class and line number | Missing when an error has no cause |
| `count`, `bytes` | number | |
| `files`, `withoutRow`, `due`, `otherKeys`, `leftOut` | numbers of objects in the bucket `vault` (02, section 12.3), only with the events `object_garbage_counted` and `object_garbage_stopped` | `1000`, `1`, `0`, `0`, `0` |

Not in the log: `sub`, `LogUserId`, vault ID, document ID, address, query, body, cookie, header, file name, message of an exception, SQL, AI text. A request ID connects a user report with the log. A job ID, a method ID, a period ID and the ID of a data key are random and tell nothing without the database.

### 16.2 `SafeLog`

```java
public enum LogEvent { SERVICE_STARTED, START_REFUSED, START_WARNED, MIGRATE_ENDED, MIGRATE_FAILED, RELEASE_FILE_REFUSED, INSTANCE_LOCK_WAITS, INSTANCE_LOCK_TAKEN, INSTANCE_LOCK_LOST, REQUEST_ENDED, REQUEST_FAILED, JOB_CLAIMED, JOB_ENDED, INTAKE_ENDED, SECURITY_ALARM, DATABASE_FAULT, AI_PROVIDER_OFF, AI_PROVIDER_WARNED, PACK_ANSWER_REFUSED, IDEMPOTENCY_PURGE_FAILED, DELETION_RUN_FAILED, OBJECT_PURGE_ENDED, OBJECT_PURGE_FAILED, OBJECT_GIVE_UP_FAILED, OBJECT_GARBAGE_COUNTED, OBJECT_GARBAGE_STOPPED, OBJECT_GARBAGE_NOT_COUNTED, OBJECT_GARBAGE_DELETED, OBJECT_GARBAGE_FAILED, OBJECT_GARBAGE_RELEASED, OBJECT_GARBAGE_RELEASE_FAILED, DELETE_LIST_TARGET, DELETE_LIST_SEEN, DELETE_LIST_CONFIRMED, DELETE_LIST_REFUSED, DELETE_LIST_CHECKED, DELETE_LIST_NOT_CHECKED, AFTER_RESTORE_WAITS, AFTER_RESTORE_PLANNED, AFTER_RESTORE_LEFT_OUT, AFTER_RESTORE_ENDED, STORAGE_AWAY, STORAGE_BACK, STORAGE_MARKER_SEEN, STORAGE_MARKED, STORAGE_MARK_FAILED, LOGIN_REFUSED, ACCOUNTS_SCOPE_MISSING, ACCOUNTS_SCOPE_NOT_CHECKED, ACCOUNT_LOGIN_NOT_DELETED, SESSION_END_FAILED, VAULT_CLOSE_FAILED, METHOD_CONTENT_DAMAGED, VAULT_CONTENT_DAMAGED, PERIOD_CONTENT_DAMAGED, KEY_CHANGE_STEP_ENDED, KEY_CHANGE_STEP_FAILED, KEY_CHANGE_STOPPED, RECORD_CONTENT_DAMAGED, DOCUMENT_MARKS_NOT_READ, RECORD_FORMAT_UNKNOWN, RECORD_MOVED, LIBRARY /* ... */ }

public final class SafeLog {
    public static void info(LogEvent event, Field... fields) { ... }
    public static void warn(LogEvent event, Field... fields) { ... }
    public static void warn(LogEvent event, Throwable cause, Field... fields) { ... }   // class names only
    public static void error(LogEvent event, Throwable cause, Field... fields) { ... }  // class names only
}

public sealed interface Field permits IdField, CodeField, NumberField, TimeField, CommitField, SqlField, ProviderField, PackField, RecordField, HashField { }
```

There is no method that takes a free text. `CodeField` takes only an enum and writes its `toString()`, so an enum of routes can give the template. `CommitField` takes only a full commit ID, `SqlField` only a SQLSTATE or the name of a constraint, `ProviderField` only a text with the form of a provider ID, `PackField` only one with the form of a pack ID, `RecordField` only one with the form of a table name, and `HashField` only a SHA-256. `TimeField` is `durationMs`; `ts` comes from `SafeLog`. The name of a field is a constant of its type, so another name cannot be made. `agent` has a small copy (README 3.1, rule 6). `gateway`, `sandbox-runner` and `docproc` use the same fields and the same idea.

**`document_marks_not_read`** (WARN, only with `count`): a document or an upload was deleted, and so many other records of the vault did not open: documents, and uploads of copies. Such a document keeps its mark. A copy whose upload does not open can not take the place of the deleted paper, and its mark moves like the others (part 05, section 11.3). The line names no vault and no document. **The operator does nothing for the deletion.** The damage itself has its own line when a list reads these records (`record_content_damaged`). A record in an unknown format is different: the deletion itself also writes one `record_format_unknown` for each such record.

**`login_refused`** (WARN, with `requestId`, `failureCode` and, if there is a cause, `errorClass`): a person came back from Keycloak to the callback and is not logged in (01, section 12). The line names no person, no state and no code. The class is `LoginRefusal`.

| `failureCode` | What happened | The operator |
|---|---|---|
| `no_answer` | Keycloak did not answer, or the connection ended before its answer (then `errorClass` is `java.lang.NullPointerException`, because Quarkus loses the cause). The browser is on the welcome page with the reason | does nothing for one line. For many, looks at Keycloak and at the way to it |
| `code_refused` | Keycloak did not take the code: it is too old or was used before, or the secret of the client is wrong | does nothing for one line. If nobody can log in, looks at the secret |
| `token_refused` | The token is not good: signature, times or nonce | compares the clocks of the two servers |
| `callback_refused` | Keycloak sent the browser back with an error. Rarely: the address has two states, or no code and no error; the cookie of the started login does not fit its own name or has no nonce; the answer of Keycloak has no ID token | nothing for one line |
| `state_gone` | This browser has no cookie for the state in the address. The cookie lives 5 minutes (the default of Quarkus), so the login took longer, or somebody opened an old address. Or the state is of another browser or of another login, for example in a foreign link. The name of the cookie holds the state, so it is the same line when this browser has started a login of its own. Nobody is logged in | nothing |
| `other` | For example a broken cookie. `errorClass` says more | nothing for one line |

**`object_give_up_failed`** (WARN, only with `errorClass` and `errorAt`): the write of a file failed, and then the service could not mark its row either (02, section 12.2). If the row is still `WRITING`, `ObjectPurge` takes it when it is older than L18. If it is `STORED`, the last transaction ended well and only its answer was lost: the document is there and stays. **The operator does nothing for one line. Many lines mean a fault of the database:** look at PostgreSQL and at `database_fault` near them.

### 16.3 Logs of foreign libraries

Libraries write messages that we do not control: a parser can put a part of a document into an exception. So the log handler has a second wall:

- **After start-up:** a record that does not come from `SafeLog` is written without its message: `event: "library"`, logger name, level, `errorClass`, `errorAt`. The message is dropped. Below INFO the whole record is dropped. The class of a cause of the cause is not written.
- **During start-up**, before the ready state and before any vault can open: the full message is written, because configuration faults need it. This is the plain form of Quarkus, not JSON.
- **The start ends** when all ports are open, or with the first request to the public port if that is earlier. So a port in use is readable. No vault can open before a request.
- Then `LibraryLog` replaces every handler, also one that the configuration added for a file, a server or one category. So no key brings a message back.
- A fault that ends a thread is also a `library` record. Without this, Java prints its message.
- What a library prints to standard output or standard error itself does not pass the handler. T-CAN-01 searches the whole output of the container.
- This is the same in all stages. A looser mode for developers would make the canary test useless.
- Root level is WARN, own packages INFO.

### 16.4 Other parts

| Part | Setting |
|---|---|
| `web` | Section 9 |
| PostgreSQL | `log_statement=none`, `log_min_duration_statement=-1`, `log_parameter_max_length=0`, `log_parameter_max_length_on_error=0`, `log_min_error_statement=panic`, `log_error_verbosity=terse`, `log_min_messages=log`. The last one keeps errors of statements out of the log, because the message itself can hold a value: `invalid input syntax for type integer: "..."`. The service logs the SQLSTATE code instead. Start, stop, crash and refused logins stay in the log |
| JDBC driver | `logServerErrorDetail=false` |
| Quarkus HTTP access log | off, and start check 15 refuses it. Our filter writes `REQUEST_ENDED` for each request to the public and to the internal port, also for a refused one. `route` is a constant of the list `Route`: the template, or `none`. A method outside the list is `OTHER`. The health port writes no line |
| Keycloak | WARN; login events in its database, 30 days (T). Two more settings, because Keycloak would write the name of a user into the log. `org.keycloak.services.resources.admin` is on ERROR: an operator typed a password that the rule refuses. The listener `jboss-logging` writes its events only on DEBUG: a failed login in the realm `master` |
| SeaweedFS | object names are random; lowest level: `-stderrthreshold=ERROR`, only errors |
| Sandboxes | no container log, or fixed codes only (part 04) |
| Traces | none in the MVP |

Technical logs are kept 14 days (T). They are not the access log (part 02), which has its own table and time (L70).

---

## 17. Metrics

Prometheus format on port 9000, path `/q/metrics`, extension `quarkus-micrometer-registry-prometheus` (name: check). Labels come only from fixed lists. Never a user, vault, document, file type or year.

| Metric | Type | Labels |
|---|---|---|
| `http_server_requests_seconds` | histogram | `uri` (template), `method`, `status` |
| `docvault_open_vaults` | gauge | - |
| `docvault_index_bytes` | gauge | - |
| `docvault_unlock_total` | counter | `result`: `ok`, `failed`, `refused`, `capacity` |
| `docvault_jobs` | gauge | `type`, `state` |
| `docvault_job_oldest_seconds` | gauge | `state`: `QUEUED`, `RESULT_STORED`. For `RESULT_STORED` only jobs whose vault is open now |
| `docvault_job_duration_seconds` | histogram | `type`, `result` |
| `docvault_job_end_total` | counter | `type`, `code` |
| `docvault_ocr_page_seconds` | histogram | - |
| `docvault_ai_tokens_total`, `docvault_ai_cost_micros_total` | counter | `provider`, `direction` |
| `docvault_deletion_oldest_seconds` | gauge | - |
| `docvault_runner_last_seen_seconds`, `docvault_signature_age_seconds` | gauge | - |
| `docvault_backup_age_seconds` | gauge | `kind`: `database`, `objects`, `restore_test` |
| `docvault_security_alarm_total` | counter | `kind` of section 19.2 |
| `docvault_runner_units`, `docvault_runner_unit_start_seconds` | gauge, histogram | `sandbox`: `a`, `b` |

A request without a known route gets the label `uri="UNKNOWN"`. The canary test reads this endpoint too, because a wrong setting can put real paths into labels.

One user in the system means that "one failed unlock" points to this user. This is accepted: the operator already sees job states and cost per user ID (FR-91).

---

## 18. Operator data

Page P30 reads three paths (README 8.6, role `operator`). Part 03, section 14, fixes the bodies. The sources:

| Path | Fields | Source |
|---|---|---|
| `/api/admin/ops/jobs` | Counts by type, state and failure code; list with job ID, type, state, attempt, tries, times, cost | Worker role, readable columns of `vault.job` |
| `/api/admin/ops/users` | `sub`, cost and reserved cost of the month, padded size of stored objects | Worker role on `vault.stored_object`, `vault.ai_month`, `vault.vault` (`id`, `owner_sub`) |
| `/api/admin/ops/system` | Version, open vaults, runners (last sign of life, version, signature time, units), index memory, last backup, last object copy, last restore test, oldest waiting deletion | `ops.runner_state`, memory, status file of the backup job |

- **Backup age:** the backup job writes `ops/backup-status.json` into the bucket `control` after each good run: kind, end time, size, count of objects (form: section 20.2). `vault-service` reads it every 10 minutes (T).
- The class is `OpsReadDao` (part 02) with the worker role.
- No name, email, document count or type is shown. The email of a `sub` is in the Keycloak admin console.

---

## 19. Alarms

In the MVP only the owner uses the app. The operator page shows the state. Alarms with a message are required from the gate step (NFR-66), but the rules file exists earlier and is tested.

### 19.1 Rules (`deploy/alarms/docvault-rules.yaml`), all values (T)

| Alarm | Condition | Runbook |
|---|---|---|
| Service down | No good answer of `/api/public-config` for 5 min, asked from **outside** the cluster | R01 |
| Not ready | `vault-service` not ready for 5 min | R01 |
| Backup old | Database or object copy older than 26 h | R02 |
| Daily backup failed | Entry `daily_run` of the status file older than 26 h. An extra dump does not count | R02 |
| Restore test old | Older than 100 days | R03 |
| Queue stuck | Oldest `QUEUED` job older than 15 min | R04 |
| Results wait | Oldest `RESULT_STORED` older than 5 min while its vault is open | R04 |
| Runner lost | No sign of life for 2 min | R04 |
| Signatures old | Older than 3 days (warning), 6 days (error) | R04 |
| Deletion late | A deletion task that is not `DONE` or `CANCELLED`, and whose `due_at` is more than 24 h ago. Also a `PLANNED` one: a busy vault can hold it (02, section 14.1). Not an `UNLOCK_METHOD` in step `NEW`: after a restore it waits until the user replaces the old method, maybe for months (02, section 14.3) | R05 |
| Error rate | More than 2% `internal_error` in 10 min | R01 |
| Memory | Index memory over 80% of L60 | R01 |
| Certificate | Ends in less than 14 days | R07 |
| Disk | Less than 20% free on a data volume | R01 |
| Security | `docvault_security_alarm_total` grows | R06 |

### 19.2 Security alarms

Made in `vault-service`. Counting per user happens in memory. The metric and the technical log get only the kind; the access log gets `SECURITY_ALARM` with the `LogUserId`. `vault_epoch_wrong` is only in the technical log.

| Kind | Condition |
|---|---|
| `many_not_found` | More than 30 answers `not_found` on ID paths for one user in 5 min |
| `many_failed_unlocks` | Limit L08 reached |
| `method_list_damaged` | Check value of the method list is wrong |
| `second_key_refused` | A job token was used with a second public key |
| `isolation_not_proven` | A probe failed |
| `session_mismatch` | Vault cookie with another `sub` or `sid` |
| `session_row_damaged` | The right cookie does not open `locked_vault_key` of its session row, and the epoch is not old (01, section 11.3) |
| `old_key_left` | A row of `vault.old_vault_key` is there, and no key change needs it |
| `old_row_unreadable` | A data key does not open with the vault key of its epoch. At an unlock: this vault key is gone or never was. Once for each unlock. During a key change: no key opens the row, or its epoch was a wrong one and the service has saved it. One line for each row, with `dataKeyId` and `recordType`, max 500 lines in a run, then one line for each step with the `count` of the others. The access log gets one line for each step. The key change in the set-up does the same in its one step |
| `key_change_stopped` | A key change cannot end, so the old vault key stays. Or it runs for more than 24 hours and did not stop in the last 24 hours. Once for each unlock, also when both are true (01, section 16.1) |
| `vault_epoch_wrong` | The vault in memory has another epoch than the database, no key change runs, and the vault is not `CLOSING` |
| `corpus_signature_wrong` | A release or source version does not match its signature |
| `object_changed` | A stored file does not open or has another size than its record says, or a page image does not match the hash in its page set (05, section 4) |
| `false_delete_entry` | An entry of the delete list names something that lives and that nobody deletes (02, section 14.3). Only in the technical log, because no person did anything to a vault. With `entryId` and `targetType`. Runbook R05, section 9 |
| `old_record` | A record is older than its entry in the index (05, section 14.5) |

An alarm message holds the kind, the time and a link to the operator page. No user ID. The channel (mail or a messenger) is an owner decision.

---

## 20. Backup

Targets: each day, lose max 24 hours, restore in max 8 hours (T), nothing older than 35 days (NFR-54, NFR-55, L72).

### 20.1 What is saved

| Data | How | Not saved |
|---|---|---|
| Database `docvault` | `pg_dump --format=custom --no-unlogged-table-data`, role `docvault_backup` | Rows of the schema `session`. The **table definitions** stay in the dump, or a restore would lack them |
| Database `keycloak` | the same, role `keycloak_backup` | - |
| Bucket `vault` | Copy of new objects. Objects never change, a new version is a new object | - |
| Bucket `corpus` | same | - |
| Bucket `control` (delete list) | Own copy to a **separate** place | Never in the normal backup: a restore must not bring back an old list |
| Configuration and secrets | The owner keeps them outside the system, encrypted | - |

Disk snapshots are not backups: they would copy the session table.

### 20.2 Steps of the job

1. Make both dumps. Pipe each through `age` (public key) straight to the backup place. No dump touches a disk. `/ops/backup.sh` of `ops-tools` does this with `/ops/dump-stream.sh`, one database after the other (details below). **`docvault` is the first one:** the account deletion needs this order after a restore (02, section 14.2).
2. **Then** count, and copy the new objects of exactly this count, and the delete list. This order matters: a row in the dump always finds its object. An object without a row is harmless.
3. Objects that are gone on the live side move to `removed/<date>/` at the backup place.
4. The job counts before it moves. If more than 20% (L84) **and** more than 10 (L85) of all objects in the copy would move in one run, it stops. Then nothing moves in this run. **The stop stays until a person has looked and signed**, decided by the owner on 01.01.2027. In this time no run moves or deletes anything at the backup place, and new objects are still copied. So the alarm "Daily backup failed" comes after 26 h and stays. This stops a fault or an attacker from emptying a large copy at once. The rules are below, under "The stop".
5. Read the new dumps back: size, `age` header, and the hash that was made while writing. The job cannot open them, because the private key is not there.
6. Delete dumps older than 34 days, `removed/` folders older than 33 days, and copied files of the delete list older than 40 days (L73). With one run per day no dump and no object is then older than 35 days. This step comes after step 5: a run without a good new dump deletes nothing. A stopped run does not reach this step.
7. Write `ops/backup-status.json`.

**Both dumps of step 1.** `backup.sh` makes one ID per run, the time in UTC, for example `19700101T000000Z`. The objects are `dumps/<run>/docvault.dump.age` and `dumps/<run>/keycloak.dump.age`, each with its `.sha256`. A run is good only if both hash files are there and fit. An extra run that ends with a code before its copy is complete takes the hash files of its own dumps away again ("The stop", below).

- The first fault stops the job with exit code 1, and no later step runs. So the old status file stays. The codes are `docvault_failed` and `keycloak_failed`, after the code of the stream, `config_not_valid` with the name of the variable or file, and those of steps 2 to 7 below.
- All connections check the certificate and its name: PostgreSQL always with `sslmode=verify-full`, and the live storage and the backup place must have an `https` address. The variables `PGSSLMODE` and `RCLONE_NO_CHECK_CERTIFICATE` do not change this.
- Files in `/run/secrets`: `db_backup`, `db_keycloak_backup`, `s3_backup`, `s3_backup_read`, `s3_backup_status` and `backup_recipient` (the public key).
- Variables: `PGHOST` and `PGSSLROOTCERT`. For the live storage `DOCVAULT_S3_ENDPOINT`, `_PROVIDER` (a name of `rclone`), `_KEY_ID`, `_STATUS_KEY_ID`, `_BUCKET_VAULT`, `_BUCKET_CORPUS` and `_BUCKET_CONTROL`. For the backup place `DOCVAULT_BACKUP_S3_ENDPOINT`, `_PROVIDER`, `_KEY_ID`, `_BUCKET` and `_BUCKET_CONTROL`. `RCLONE_CA_CERT` only for an own CA.
- The log holds the ID of the run, the hashes, the codes, how many objects were in the copy and are gone, how many files were deleted, and since when the copy is stopped. It holds no name of an object. Only the command `look`, which a person starts, prints names. `ci/backup-cases.sh` tests all this with `TEST-` data.

**The objects of steps 2 to 4.** The same script does them after both dumps. `ci/backup-object-cases.sh` tests them.

| At the backup place | Content |
|---|---|
| `current/vault/<key>`, `current/corpus/<key>` | The copy of the live objects. The keys are those of part 02, section 12.1 |
| `removed/<yyyy-mm-dd>/vault/<key>`, and the same for `corpus` | Objects that were gone on this day (UTC) |
| `stop/mark` | Only during a stop: since when, how many objects were gone, and the sign of a person |
| Other bucket `_BUCKET_CONTROL`: `deleted/<yyyy-mm-dd>/<uuid>.json` | The copy of the delete list. The job refuses the bucket of the dumps here |

- An object with a name that is in the copy is not copied again, because objects never change. So a damaged or replaced live object does not replace the good copy.
- From the bucket `control` only `deleted/` is copied. A file that is gone on the live side stays in the copy until step 6.
- The limit counts the objects in `current` before this run, both buckets together, with the marker `installation.json` of `vault`. The job counts and decides **before** it copies, so an object that goes during the copy counts in the next run.
- **It compares names, not only numbers, and copies only the names of this count.** "Gone" are the names that are in the copy and not on the live side. "New" are the names that are on the live side and not in the copy, and only these are copied. An object that comes after the count waits for the next run. Else it would hide a loss of the same time: 11 of 50 go and 5 come between count and copy, and the next run would count only 11 of 55. A row in the dump still finds its object, because the count comes after the dumps. An object that goes before its copy is no error. The count is not one moment: the job lists `current`, then `vault`, then `corpus`. What goes from `vault` after its list, while new objects come into `corpus` before the list of that bucket, can still hide in this way. This time is only that of one list.
- The new objects and the delete list are copied during a stop too, because the dumps of the run need them. There is one exception: too many objects are gone and no mark is there for sure ("The stop", below).
- Codes: `list_failed`, `copy_failed` with `vault`, `corpus` or `control`, `too_many_gone`, `stop_not_read`, `stop_not_written` and `move_failed`. A list that breaks stops the job. It never counts as an empty list.
- The lists of names are in `/tmp`, in memory. 16 MiB are enough for about 150,000 objects (calculated, not tested).

**The stop.** `backup-stop.sh` holds these rules, and `backup.sh` reads it. `ci/backup-stop-cases.sh` tests them.

- **The mark is the object `stop/mark` at the backup place, beside the copy that it protects.** There it survives a restart, a new container and a lost disk of the live side. The job can read and write there already, so it gets no new key. The app has no key for this place, so nothing in the product can end a stop. The bucket `control` is not the place: the app can write there, and it can be lost together with the live objects.
- Its first line is `{"since":"1970-01-01T00:00:00Z","objects":50,"gone":11}`. A sign adds `signedAt`, `signed` (how many objects it covers), `names` (the SHA-256 hash of their names), and then the names, one in each line.
- **Each run reads the mark before it moves or deletes.** As long as it is there, no object moves, no dump, no folder of `removed/` and no entry of the delete list is deleted, whatever their age is. This is also so when the share falls below L84, when 10 or fewer are gone, when all objects come back, and after any time. Example: 11 of 50 are gone and 5 are new. The first run stops. The next one counts 11 of 55, which is only 20%, and stops too. So do the new tries of a failed daily run (section 14.2).
- A stopped daily run sends and checks its dumps, copies the new objects, writes `stop since <time>` and ends with `too_many_gone`. It leaves the status file, so `daily_run` gets old and the alarm stays each day.
- **An extra dump ends well during a stop**, else each look at the request would make one more. It deletes no older extra dump, and it keeps the old `daily_run`. So the alarm "Daily backup failed" stays.
- **An extra run counts and decides too, before its dumps,** because it copies new objects. If it is the first run that finds too many gone, it writes the mark, copies and ends well. The next daily run then ends with `too_many_gone`.
- **It counts and decides again after its dumps, just before the copy,** with the same limits and the same stop. The dumps need time, and objects can go and come in it. So its log has the line `objects <n> gone <m>` twice, and the second one decides what is copied. If this count finds the loss, the run writes the mark. Then it copies and ends well as above: the mark remembers the loss, and with their objects the dumps are complete. **If the mark is not there for sure, the run ends before the copy.** The next try counts the same loss before its dumps. As long as the mark still cannot be written or read, it ends there and makes no dump. When this works again, it writes the mark, copies and ends well.
- **An extra run that ends with a code before its copy is complete deletes the `.sha256` of its own dumps.** The code does not matter: a dump that fails, a list that breaks just after the dumps, no sure mark, or a copy that breaks in the middle. The rows of these dumps can name objects that are not in the copy. So they do not look like a good backup, and the request still counts. It touches no file of another run. Two gaps stay, and then only the old status file says that these dumps are not good: the deletion fails too (`delete_failed` with the name of the database), or something kills the run between its first dump and the end of its copy. If the storage stores a `.sha256` but the job gets an error for it, this one file can stay too: the run then never has both hash files, so it is no good backup.
- A daily run that ends before its copy is complete keeps the hashes of its dumps, because a new dump of the database can be worth more than an old one. Its exit code and the old status file say that objects can be missing.
- **When the mark cannot be read, nothing moves and nothing is deleted:** `stop_not_read`. This is also so for a mark with unknown content and for another file below `stop/`. Only an empty list without an error means that there is no stop. **If more than both limits are gone in such a run, and the job does not know for sure that a mark is there, the run ends before it copies the new objects.** With a damaged mark it copies them, because this mark stops the next run too. Below the limits an extra run writes its status first and then ends with this code.
- **When the mark cannot be written, the run ends with `too_many_gone stop_not_written`.** It has not copied the new objects then.
- **Why no copy in these two cases?** Without a mark nothing remembers the loss. With the new objects the copy would be larger: 11 of 50 would become 11 of 55, and the next run would move the 11. So the next run counts the same copy and stops. An extra run ends the same way, and it makes no dump when its first count finds the loss: else each try, every 30 minutes, would leave one more.
- **One gap stays in these two cases:** if enough objects come back before the next good run, it counts a smaller part, goes on and moves the rest. R02, section 4, says what a person looks at first.
- **Only a person ends a stop, in two steps** (R02). `backup.sh look` changes nothing. It shows since when the copy is stopped, how many objects are gone, their part, their names (random IDs, no name of a document) and the `state`: a hash of this stop and of exactly these names. `backup.sh confirm <state>` counts again. Another state is refused with `state_changed`, and without a stop it ends with `no_stop`.
- **The sign covers only the objects that the person has seen.** If one more is gone at the next run, this run stops too, and the person looks again. If fewer are gone, the sign still covers them. So a move that broke in the middle goes on.
- **A sign counts once.** It is valid for its names until the mark is deleted, and the job deletes the mark after the move. If this fails (`delete_failed`), the job writes the mark again without the sign. So the copy stays stopped, and a person looks and signs again. Without this, the same objects could come back, go again and move without a new look, each day. **One gap stays:** if the mark can be neither deleted nor written (`delete_failed stop_not_written`), or if the run dies between the move and this step, the sign stays valid for its names until a later run ends the stop. It never covers another object.
- After the sign the next daily run is a normal one. The objects move to `removed/<date>/` with the date of this run, so their 33 days start then. After the move the job deletes the mark. In the same run step 6 deletes what got too old during the stop.
- No setting ends a stop, and no new version. With another name of the backup bucket the job begins a new copy there, and the stopped one stays as it is. **A version from before this rule does not know the mark.** So do not go back to one during a stop.
- **Who can end it all the same?** Each person with the key of the backup place: this key can delete the mark, and the copy too (R06).
- **Times:** during a stop L72 is not kept, and a deleted file stays in the backup until the sign and up to 35 days more. The privacy page says so. The delete dialog says "35 days or more", and this stays true. The live delete list loses its entries after L73, but the copied list keeps each one during the stop. So a restore of an old dump still finds them.
- **No update during a stop** that needs a good end of the daily run (part 11): the run does not end well.

**Two runs at once, and a restore.** In a cluster only one backup pod runs at a time, also for `look` and `confirm` (section 14.2). On the local stack a person must see to it. A run also reads the mark again just before it moves and before it deletes. If it changed since the start of the run, the run ends with `too_many_gone`. Between this look and the move a short gap stays. A restore needs the backup jobs switched off (section 21, step 1). A run that came in between finds a half-filled bucket. Above both limits it stops: then the copy is complete, and a person looks and signs after the restore. Below them it moves the objects to `removed/<date>/`, and the restore must look there too (section 21, step 5).

**What the limit counts, and what it does not stop.** The number 10 is a decision of the owner of 31.12.2026: with 4 files, one normal deletion is 25%, and an alarm for normal use is soon ignored. Exactly 10 objects never stop the job. 11 stop it when they are more than 20%.

| List of the job | Does the limit hold? |
|---|---|
| Objects of `vault` and `corpus` | Yes, for the sum of both |
| Delete list from the bucket `control` | No. An entry that is gone on the live side does not move. It goes only by its age (step 6) |
| Dumps | No. They go only by their age, and only after the new ones were read back well |

- A list that breaks and a bucket that is not there stop the job as before, with any number of objects. **An empty list without an error is no fault of its own:** it counts as "all are gone".
- **A copy with 10 or fewer objects can lose all of them in one run.** They lie in `removed/<date>/` until step 6 deletes this folder. In this time a restore finds them there (section 21, step 5).
- **Each run counts for itself, daily or extra.** A loss that is not above both limits in any run does not stop the job. New objects that an earlier run copied make the part smaller: with 10 of 50 gone and 5 new, an extra run copies the 5. If one more goes after it, the daily run counts 11 of 55.
- **10 objects each day are never stopped.** So a fault or an attacker with the right to delete can empty a copy of 100 objects in 10 days, and no alarm comes from this limit. In a large copy, up to 20% in each run were never stopped either. Each object still lies in its folder of `removed/` for the normal time. The log line `objects <n> gone <m>` and the `count` of the status file show it only to a person who looks.
- **Who finds a live bucket that is empty or the wrong one?** If the service uses it too, its marker is missing or foreign: the service is not ready (`wrong_bucket`; 02, section 12.4), and the alarm "Not ready" comes. For an empty `vault` the daily count also writes `object_garbage_stopped` with `storage_empty` (R05), without an alarm so far. **If only the setting of the job names a wrong, empty bucket, nothing finds it** when 10 or fewer objects of the copy, or 20% or less of them, come from this bucket: the limit counts both buckets together, the job does not read the marker, and `corpus` has none. Then the copies are deleted at the end of their time in `removed/`.
- One document can have more than one object: its file, and later the texts and images of its pages. So in a small copy the deletion of one long scan can still stop the job.

**Steps 5 to 7.** `backup-keep.sh` holds them, and `backup.sh` reads it. `ci/backup-keep-cases.sh` tests them with a moved time and plants each fault.

- **Two clocks.** The job looks at its own clock and at the time that the backup place gave to the last file of the new dumps. If they are more than one hour apart (T), or if the ID of the run is not from the last 24 hours, the run ends with `clock_wrong` before step 3. The age counts from the earlier clock.
- **Two witnesses for each file.** A file is old only if its name says so **and** the time that the storage gave it. So a new file with an old name, made while a clock was wrong, stays.

| Below | Age by the name | Age by the storage |
|---|---|---|
| `dumps/` | the run is 34 days old | 34 days less one hour, because not each run needs the same time |
| `removed/` | the end of the day is 33 days old | 33 days |
| `deleted/` in the bucket `_BUCKET_CONTROL` | the end of the day is 40 days old | 40 days since the copy, and the entry is gone on the live side. Else the next run would copy it again |

- The job deletes only below these three folders. It makes all lists first. A name with another form, or from the future, ends the run with `name_not_known` and nothing is deleted: a person looks, because the job does not know how old the file is.
- After a run with a wrong clock, a person deletes the dumps that have a name from the future. Until then each daily run ends with `name_not_known`.
- The dumps of the run itself are never old: their ID is from the last 24 hours, and they were read back well just before. So a good dump is always left.
- Codes: `read_back_failed` with the name of the database, `clock_wrong`, `name_not_known`, `list_failed`, `delete_failed` and `status_failed`. After each of them the old status file stays, so the alarm "Backup old" comes.

The status file has one entry per line. `count` is the number of dumps or of objects in `current`. The restore test writes its own entry, and the job keeps it. Only the daily run writes `daily_run`. An extra dump keeps the old one, so it cannot hide that steps 3, 4 and 6 fail:

```json
[
{"kind":"restore_test","endedAt":"1970-01-01T00:00:00Z","seconds":1},
{"kind":"daily_run","endedAt":"1970-01-01T00:00:00Z"},
{"kind":"database","endedAt":"1970-01-01T00:00:00Z","bytes":1,"count":2},
{"kind":"objects","endedAt":"1970-01-01T00:00:00Z","bytes":1,"count":1}
]
```

**The stream of step 1.** `dump-stream.sh` gets the public key and the target. It looks at the exit code of each part and ends with one fixed code: `dump_failed`, `encrypt_failed`, `upload_failed` or `hash_failed`. It hides the messages of the tools, because they name hosts and tables. It prints two hashes that were made while writing: of the dump, and of the stored object. **A dump that was cut is stored too:** when `pg_dump` dies, `age` and `rclone` see only the end of their input and finish well. So the script writes `<object>.sha256` last, with the hash of the object. A dump is good only if this file is there and its hash fits the object; nobody restores another one. Only the hash shows a cut dump that replaced a good one of the same name, because the old `.sha256` is then still there. `rclone` uploads parts of 5 MiB from memory, so one dump has max 48 GiB.

**Backup on request.** After each finished replacement of a vault code or recovery key, `vault-service` writes `ops/backup-request.json` into the bucket `control`. It holds only the time: `{"requestedAt":"1970-01-01T00:00:00Z"}`. A second CronJob looks every 30 minutes (T). If the request is newer than the last good database dump, it runs steps 1, 2, 5 and 7. The two jobs never run at the same time: whoever starts them must see to this, the script has no lock. The chart does it (section 14.2). The extra dump replaces the older extra dump of the same day. Reason: a restore of a backup from before the change refuses the old code or key, and if both were replaced, nothing opens the vault (section 21, step 10). A gap of about 30 minutes stays. So the restore uses the newest good dump first.

- During a stop it deletes no older extra dump ("The stop", above).
- The command is `backup.sh request`. Its run has `-extra` at the end of its ID, for example `dumps/19700101T000000Z-extra/`. The dump of the daily run is never replaced, and an extra dump replaces an older one only after it was read back well. Step 6 of the daily run deletes extra dumps by age too.
- The time of the request is compared with the **start** of the last good run, because its dump holds nothing that came later. The last good run is the newest one with all four files that is not later than the end time in the status file. So a dump that was not read back well does not count.
- Without a request the job writes `no request` and ends well. A request in another form ends it with `request_not_valid`.

Why `age` when the content is locked: the dump also holds readable technical data and the logins of Keycloak. `age` is a tool for this one job; it is not part of suite 1 and never sees vault keys. `ci/dump-stream-cases.sh` proves the stream with a test key.

### 20.3 Backup place

- Another account and another building than the live data. From the gate step: in Switzerland, with object lock.
- The key of the job may read, write and list. A move in step 3 is a copy and then a deletion in `current`, so the key also deletes there. It deletes nothing else, except by age in step 6, an older extra dump, the `.sha256` of an own extra dump that got no copy, and the mark `stop/mark` after the sign of a person. If the storage can limit a right to some folders, its settings say the same: below `stop/` the key needs to read, write, list and delete.
- **The storage itself has no rule that deletes by age at this place** (a life-cycle rule), also not in the bucket of the delete list. Such a rule knows no stop. It would delete the mark `stop/mark`, and also objects in `current/` that are still in use. Only the job deletes by age (step 6). A person must look at this in the settings of the storage: the job has no right to read them.
- For the status file the job has a third key, `backup_status` (section 12.2).
- The copied delete list has its own bucket, so that nobody restores it with the objects. Whether it also gets another account is part of the decision below.
- The place for the first production system of the owner is an open owner decision.

---

## 21. Restore

Runbook [R03](../runbooks/R03-restore.md) has the commands, the answers and what to do after each code. Here are the rules and the reasons. Time target 8 hours (T). `ci/test-restore.sh` does the same steps on the local stack with `TEST-` data (T-OPS-25). The full restore test each night is T-OPS-03 (artyomsv/scrivener#329).

| Step | Action | Who |
|---|---|---|
| 1 | Stop `web`, `sandbox-runner`, `vault-service`, `keycloak`, and switch off the jobs `backup` and `backup-request` (R02, section 2, step 2). Nobody can log in. Write down the name of the bucket `control` with which people last used the service (`docvault.storage.buckets.control`). This is the **old live bucket**: step 5 changes the settings, and step 7 needs its delete list. **After a restore that was not finished, the settings name the bucket of that try, and not the old live one. After a restore that people have used, it is the other way round:** the bucket in the settings has their newest deletions, and it is the old live one | Person |
| 2 | Make an empty database server, and **new** buckets for `vault` and `control`. Write their names into the settings. Run `db-init` (roles are not in a dump) | Person |
| 3 | Open the dumps with the offline backup key, on the restore machine, as a stream | `restore.sh database` |
| 4 | Load `keycloak`, then `docvault`, both from the **same** run | `restore.sh database` |
| 5 | Copy the files that the restored rows name into the new `vault`: from `current/vault/`, else from `removed/<date>/vault/`. The key in the new bucket begins with `o/` again. The old marker stays away | `restore.sh objects` |
| 6 | Run `after-restore.sql` with the real AI bill as the PostgreSQL superuser of the new server (below). `docvault_migrate` would see no row, because row-level security is forced | `restore.sh database`, at its end |
| 6 | Compare the buckets and start `mark-storage` (below) | Person |
| 7 | Bring the copied delete list and the one of the old live bucket together, compare them, and find out when the list was last copied (below) | `restore.sh lists` |
| 7 | Look at the list with `confirm-delete-list`, and confirm it. Without this yes the service deletes nothing by the list and is never ready | Person |
| 8 | Look at all of it once more (`restore.sh finish`). Then start `vault-service`, and not `web`. `migrate` brings the schema up. Check 12 of section 13 deletes the records on the confirmed list again, and the service is ready when this is done. Keycloak must run for the last step of the deletion of accounts, but its public path stays closed. **Step 6 must be done before this step, and never again after it** (below) | Person |
| 9 | `restore-check.sh`, first without `--real`, then with it: rows and objects fit together, nobody was here, no deleted record is back, and each vault can be opened ("The check", below). The public paths are still closed, so a stop costs only time. After a good check the script writes `restore_test` into the status file | Person |
| 10 | Do R05, section 8, for each line `old_method` of step 9, **in each restore**. This line and the query of R05 find each old vault code and recovery key that is back. The line `after_restore_left_out` in the log is not enough: after a second restore the old method can be known from the backup, while its entry is older than 40 days and gone. Then this line does not come | Person |
| 11 | If step 6 took back a planned account deletion, or if the flag `account-deletion` is on, tell the users now who must ask for the deletion again (below). Open the public paths. Switch the backup jobs on again. Files that are newer than the restored dump are gone for the next run. If it ends with `too_many_gone`, do R02, section 3 | Person |

**The script `deploy/ops/restore.sh`** of the image `ops-tools` has five parts: `look`, `database`, `objects`, `lists` and `finish`. A person starts one after the other, because between them are decisions.

- **Without `--real` a part only looks.** It gives the same answer and the same stops, and writes nothing. `look` never writes.
- **Each part can start again after a stop.** What is done stands in the comment of the two new databases (`COMMENT ON DATABASE`): the run, the step, the names of the new buckets and the numbers. So no file has to be kept, and it goes away with the database. Each part first looks if the one before it is done, and looks at the files again, not only at the note. A second start takes the run of the first one and refuses another.
- **One transaction for each dump.** The commit is sent only when each program of the stream ended well and the hash of the stored object is right. After a stop in the middle the database is empty again. The same transaction first makes sure that the database is empty.
- **It writes only into the new databases and the new buckets.** A database with one table, or with a comment of somebody else, is refused. So is a bucket with a file that this restore did not bring, and a new name that is the one of the old live bucket or of the backup place. The old bucket, the old database and the backup place are only read. Give it keys that can only read there, if the storage has such keys. The local stack has none: there the script uses `admin` and `backup`.
- **Dumps of two runs.** The ID of a run is its start, and a dump holds the time at which `pg_dump` began. The job dumps `docvault` first. So the script refuses a dump that is older than its run, a `keycloak` that is older than `docvault`, a dump that is newer than the next run of the same kind, and a dump that also lies in another run. Somebody who can write at the backup place and has the public key can make a good-looking dump: nothing signs a backup. This limit stays ([UNVERIFIED](../UNVERIFIED.md)).
- **The offline key is the input of the part `database`.** So it is in no argument, no environment, no setting and no file of the server. The opened dumps are only in pipes. `ci/test-restore.sh` stops the script in the middle and looks for a marker of the dump and for the key: on the disk, in all volumes but the one of PostgreSQL, in the logs, and in the settings, arguments and environment of the container. It first finds planted ones.
- **Only the owner lifts a question.** A line `stop <code>` is a question, and `--accept <code>` is the yes. The number is a part of the code, so a yes never covers more than what was seen. A yes to a question that does not come is a stop too (`yes_without_question`): without the old database nobody asks about the false entry that it named before, and the entry would be taken. Each other code has no such word.
- **An old database that answered once is a witness.** `lists --real` keeps this in the comment of the new database (`old=answered`). When it gives no answer later, the script asks `old_database_gone`: it can have named a false entry that is in both lists, and nobody else sees it. A start without `--real` writes nothing, so after only such starts the script does not ask. A restore that begins again has a new database, so it has no witness until the old database answers there too. An old database that never answered is no stop, because it can be the thing that was lost.
- It prints IDs, numbers, times and codes. A message of a tool is never shown, because it can hold a value.

Settings of the script: `PGHOST` and `PGSSLROOTCERT` of the new server; `DOCVAULT_S3_ENDPOINT`, `_PROVIDER`, `_KEY_ID`, `_BUCKET_VAULT` and `_BUCKET_CONTROL` of the new buckets; `DOCVAULT_OLD_S3_ENDPOINT`, `_PROVIDER`, `_KEY_ID` and `_BUCKET_CONTROL` of the old live bucket; `DOCVAULT_BACKUP_S3_ENDPOINT`, `_PROVIDER`, `_KEY_ID`, `_BUCKET` and `_BUCKET_CONTROL` as for the backup job. Optional: `DOCVAULT_OLD_PGHOST` with `DOCVAULT_OLD_PGADDRESS` for the old database, and `DOCVAULT_DELETE_LIST_DAYS` when L73 (`docvault.retention.delete-list`) is not its default of 40 days. Files in `/run/secrets`: `db_superuser`, `s3_new`, `s3_old`, `s3_backup`, and `db_backup` for the old database. `deploy/local/compose.restore.yml` has all of them for the local stack.

In a cluster the two scripts, `mark-storage` and `confirm-delete-list` need a pod that a person makes by hand. The chart has no job for them yet, and nobody has tried it ([UNVERIFIED](../UNVERIFIED.md)).

**Step 2, always new buckets.** A copy back into the old bucket could hide what is missing. In the local stack the names stand in `.env`, and the rights of the S3 keys follow these names.

**A try that nobody finished** leaves a volume and two buckets with the restored data, also with records that people had deleted. So their names are noted too, and they go with the old data, at most 35 days later (NFR-55).

**Step 5, only files with a row in `STORED`.** A file without a row has no key any more, so nobody can open it. It can be a document that a person deleted, so it must not come back either. The script compares the number and the size of each file with its row. A file with a wrong size in the new bucket is no loss when the backup has the good one (`new_file_damaged`): the script never replaces a file, so a person deletes it. A missing file is named by its random ID and needs the yes of the owner. The bucket `corpus` is not restored yet: no service reads or writes it. This comes with the corpus.

**Step 6, a backup from before `V20`:** run `migrate` **before** `after-restore.sql`. Without the column `restored_at` nothing would say that the delete list must be read, so the script stops with `migrate_first`.

**Deletions without an entry.** An entry can be missing in both lists. Then the record comes back, and only the old database knows that it was deleted. So the script compares with `vault.deletion_task` of the old database, if it answers:

| What it finds | What it does |
|---|---|
| A task in `RUNNING` or `DONE` without an entry, and the backup has the record | A line `note`, and the question `deletions_not_listed_<n>`. There is no tool that deletes such a record before people can log in |
| An entry whose task names another record, another vault, or a deletion that never began | A line `other_task`, and the question `entries_not_of_task_<n>`. Only this finds a false entry that is in both lists. After the yes the entry is left out, for the same reason as a changed one (step 7). Then the record of the task has no entry, and it counts in the row above |
| An entry without a task | A line `no_task`, only as information. There are two normal reasons: a finished task is deleted after 30 days, and the deletion of an account deletes the other tasks of this user |

**A gap stays when the old database does not answer.** Nobody can see which records are in it. So tell the users the time from which it counts, and ask them to look at what they deleted since then:

- With the live list: about one minute before the fault. Also each record that was deleted while S3 or the bucket `control` was away (`deletion_run_failed` or `storage_away` in the log).
- Without the live list: all the time since the start of the **restored** run. The script says this time (`no_live_list`). A record that was deleted before is not in the restored rows, so it cannot come back. A newer time would be a guess: a run with good dumps can have failed before it copied the list (`copy_failed`, `list_failed`, `stop_not_read`), its files look complete, and only the lost bucket knows the last good run.

**Step 6, `mark-storage`** (rules: 02, section 12.4). It comes after the files and before the delete list. So for `vault` its `count` is the number of files that step 5 copied, and for `control` it is 0. Another number has a reason that a person must find before `--real`.

**Never use `--replace <markerId>` on the live bucket without a complete copy of it.** After it, the open deletion tasks of the restored database run in this bucket. Files that are newer than the backup have no row. The service does not delete them for 35 days after the new marker, and not before a person has started `release-garbage` (02, section 12.3). Start it only after the comparison of R05. When the two buckets need two different words, take new buckets. Else delete one `installation.json` by hand, and look again. `restore.sh` does not work with a bucket that was taken over: then a person does the steps 5 and 7 by hand.

**Step 7, both lists.** The copy is only as new as the last backup: without the live list, each record that was deleted after it comes back. A file has the same key in both places, so none is there twice.

- A copied entry stays. If the live file with the same key differs only in `at`, this is normal: each new try of a deletion writes its entry again with a new time. On the next day it even adds a second file with the same ID. But an ID is the one of a task, so it names one record. A live entry with this ID and another target, on the same or on another day, is the question `entries_changed_<n>`. **After the yes it is left out:** a false entry deletes a good record for ever, and a missing one only brings a deleted record back, which a person can delete again.
- When one list alone names two targets under one ID, nobody knows the true one. After the yes to `entries_unclear_<n>` none of them is taken. If the old database answers, it names the true one (`deletions_not_listed_<n>`).
- A file that the service would refuse (02, section 14.3) is no entry: a strange name or form, or a `targetType` that it cannot delete. After the yes to `entries_left_out_<n>` it stays away. Else the service would refuse the whole list.
- Entries that are only in the live list are shown. They are newer than the last backup, or false: a false entry deletes a record for ever (R06).
- **An entry `ACCOUNT` deletes the whole vault of a user and the login,** also the papers that have no entry of their own.
- `withoutTarget` of `confirm-delete-list` needs nothing, with one exception: for an `ACCOUNT` the service deletes the login at Keycloak all the same, if the restored Keycloak has it. So `count` in `after_restore_planned` can be higher than the sum of `withTarget`.
- After the yes nobody changes the list. Else the service does not use it (`list_changed`), and a person confirms again.

**When was the list last copied?** The live list loses an entry after L73, by default 40 days. So when the last copy is older, an entry can be gone on the live side that nobody ever copied. Then it is in neither place, and no number shows this, also not in a list with files. `endedAt` of `objects` in `ops/backup-status.json` of the old live bucket is the end of the last good run, and each good run copies the list. During a stop of the copy, a run that ends with only `too_many_gone` has copied it too; the log of the job shows this.

- From one day less than L73 on, so by default from 39 days on, the script asks (`last_copy_old`), and also when it cannot find the time (`last_copy_unknown`). One day is the margin for a run over midnight.
- **When the owner says to go on,** the restore goes on with the list as it is. Each record that was deleted between the last copy and one L73 ago can be back. So all users are told this time, and they look and delete again.
- **The age of the dump counts too** (`run_old`). A dump that somebody kept elsewhere for longer than L73 holds records whose entries are gone by age in both places, also when the last copy is from yesterday. The backup place itself deletes dumps after 34 days.
- If the old live bucket cannot be read, the time of the last copy does not help: each deletion after it can be missing then.

**A list with 0 files** is right when nobody deleted anything in the time of L73, and the last copy is not too old. Then it needs the same yes as each other list, or the service is never ready. But it can also mean that the files are missing, and `confirm-delete-list` cannot see the difference. "Empty" means: S3 gave a good answer for this bucket, and no file is below `deleted/`. An error is no empty list, and the script asks then (`no_copied_list`, `no_live_list`).

**Which bucket is the old live one?** Not the one in the settings now. That is the new bucket of step 2. It is empty, gives a good answer, and **has `installation.json` too, since `mark-storage --real` in step 6**. So this file alone proves nothing. All three must be true:

1. The name is the one from the notes of step 1, and it is another name than `docvault.storage.buckets.control` now.
2. `installation.json` is in it, with `"bucket":"control"`.
3. The `installationId` in this file is **not** the one of the restored database, which `mark-storage` shows.

The script looks at these three. If one is not true, it says why (`live no_marker`, `other_bucket`, `new_marker` or `not_reached`) and asks `no_live_list`. What they do not show is a bucket that is too old: after a restore that people used, the bucket of before still has all three signs, and the deletions since then are only in the newer one. So the name in the notes counts. One more sign helps: a run at the backup place that began after `endedAt` of `objects` in this bucket. It failed, or it belongs to a newer bucket, and the script asks (`newer_run`). Without a backup since then nothing shows it.

- **The note is missing:** the name is in the saved copy of the settings (section 20.1). Or it is the bucket whose `ops/backup-status.json` has the newest `endedAt` **of `objects`**. Another entry proves nothing: the check of a restore that nobody used has written `restore_test` too.
- **A restore into the same server and the same database can keep the ID** (02, section 12.4). Then the third sign is false for the right bucket. The steps above take a new server, so this does not happen. Who takes the old one sets `made_for` to empty first.
- **The exception:** you took over the old bucket in step 6 with `--replace`, and it is the bucket of the notes. Then it has the name in the settings and the new ID, and `confirm-delete-list` has read the old live list itself.

What `after-restore.sql` does, and why:

| Table | Change | Reason |
|---|---|---|
| `vault.idempotency_key` | Empty | No old answers |
| `vault.mail_outbox` | Empty | No old mail |
| `vault.consent` | End all consents | A consent that a user took back after the backup would be active again. Users must agree again |
| `vault.deletion_task` | Each `ACCOUNT` task in `PLANNED` goes to `CANCELLED`, before and after its day. All other tasks stay: another target, and an `ACCOUNT` in `RUNNING` | The person can have cancelled it after the backup. Then the first round would delete all keys for ever. To ask twice is a small harm, to lose all papers is not. Nobody could cancel a task in `RUNNING` |
| `vault.app_user` | The users of these tasks are `ACTIVE` again | The same as after a cancel by the person (02, section 14.2). Else they could not open their vault |
| `audit.access_log` | One line `ACCOUNT_DELETION_CANCELLED` for each of these users | The same as after a cancel by the person. So the access log tells them that no deletion is planned any more |
| `vault.job_attempt` | End each open attempt with `vault_locked` | Its job token must not work again. `LeaseSweep` charges its full reservation (part 04, section 5.2) |
| `vault.job` | `STARTING` and `RUNNING` go back to `WAITING_UNLOCK`, due now, without a lease. `tries` stays | Their sandboxes are gone, and this is no fault of the job |
| `ops.installation` | A new ID, once for each restored database. `marked_at` is set if it is empty. `garbage_stopped_at` is set, `garbage_permitted` is 0 and `garbage_without_row` is empty. `restored_at` is set if it is empty, and `confirmed_list` is empty | The restored copy must not delete in the old live buckets (02, section 12.4), and files that are newer than the backup must not go before a person has looked (02, section 12.3). The mark says that the delete list must be read, and the yes of an older restore does not count (02, section 14.3) |
| `ops.unknown_object` | Empty | Its times belong to an older moment of the bucket. Each object without a row waits 7 days again |
| `vault.ai_month` | Current month (UTC), each user: the highest of the restored value and the provider bill. A missing row is made | The limit must not start again at a lower number |

All other tables stay as they are: `vault.vault`, `vault.unlock_method`, `vault.old_vault_key`, `vault.key_change`, `vault.data_key`, `vault.stored_object`, `vault.upload`, `vault.page_set`, `vault.document`, `vault.value_set`, `vault.split_plan`, `vault.index_snapshot`, `vault.job_result`, `vault.agent_run`, `vault.proposal`, `vault.open_question`, `vault.period`, `vault.filing`, `vault.frozen_filing`, `session.vault_session`, `session.unlock_check`, `corpus.source`, `corpus.source_version`, `corpus.corpus_release`, `corpus.corpus_event`, `ops.runner_state`, `ops.flyway_schema_history`.

- Each table of README, section 7, is in the table above or in this list, and the script changes exactly the tables above. `AfterRestoreTest` compares the three. So a new table needs a decision here.
- `ai_cost` is the bill of the AI provider for this month in CHF. It is required: only digits, and a point before one or two decimals; 0 when there was no AI call. A person converts another currency and rounds up. With a missing or wrong value the script stops before the first change.
- The bill is one number for all users and names none of them. So it counts for each user. With more than one user, some reach their limit earlier in this month; nobody gets a higher one.
- The script is one transaction. A second run before step 8 stops the deletion of files without a row again, starts their wait again (02, section 12.3), takes back the yes to the delete list, and changes nothing more. It leaves out a table of a later version that does not exist yet, and it stops when the migration `V20` is missing. It stops when another role than a superuser runs it, or in another database.
- **Never run it after step 8.** People can use the service then. The script would take back a deletion that somebody has just asked for, and it would end new consents.
- **Never start a version of the service from before `V20` in a restored database.** It does not know the mark, so it starts and deletes nothing by the list.
- **Never start the service without it.** Then a deletion that the person cancelled after the backup can delete all keys for ever. If the service has started already without the script, do not run it now: stop the service and begin again with new, empty places (step 2).

**Planned account deletions that were taken back.** The script prints only their number, for example `planned account deletions taken back: 1`. It names nobody.

- It means: so many accounts waited for their deletion at the time of the backup. All of them stay now. Some of these people had cancelled, others still want the deletion. Nobody can see this in the backup.
- **A person who still wants the deletion must ask again, and the 7 days (L07) start again.** When the number is not 0, the operator tells this to all users, together with the time from which the data is. P27 says to each person whose deletion is planned that a restore takes it back. It does not say after a restore that this has happened: the service does not tell it yet (artyomsv/scrivener#317).
- **The number does not count a person who asked for the deletion after the time of the backup.** This request is not in the backup, so it is lost too, and nobody can see it. Who asked after this time must also ask again. So the operator says this whenever the flag `account-deletion` is on, also when the number is 0.
- A deletion in `RUNNING` needs no new request. It goes on after the start.

**The check, step 9: `deploy/ops/restore-check.sh`.** It comes after the start of the service, because only the service deletes by the list. Before this, each deleted record is still there, and that is right. It comes before the public paths open, because then nobody has lost work, and the restore can begin again.

It is a script of its own and no part of `restore.sh`. `restore.sh` has the superuser, a key that writes into the new buckets and a key for the old data. The check needs none of them: it has the roles `docvault_backup` and `keycloak_backup`, which only read, also around row-level security, and the S3 keys `backup_read` and `backup_status`. The last one can write only the status file. So a fault in the check can destroy nothing. Both scripts share `restore-common.sh`.

It looks at all of it and then names all faults at once. It prints only numbers, codes and random IDs. A file with a name that the service never makes is `another_name`.

First it looks if it is the right moment. These codes stop it at once:

| Code | Reason |
|---|---|
| `restore_not_finished` | `restore.sh finish --real` has not ended, or this is no restored database |
| `other_bucket <name>` | The settings name another bucket than the one of this restore |
| `service_not_started`, `deletions_open` | The service has not read the list, or still deletes. The first is the question of the ready path (02, section 14.3). The second asks more: also a running deletion without `after_restore` counts. The deletion of the last document of an upload starts such a task for the file, and its entry comes before the file is gone. Without this the check would show `deleted_there_<n>` for some minutes |
| `clock_wrong` | The clock and the one of the database are more than one hour apart (T), or the restore began after now |

Then it compares. `<n>` is the number of the faults:

| Code | What it finds | Owner can say yes |
|---|---|---|
| `rows_without_object_<n>` | A row in `STORED` whose file is not in `vault` | Yes: it can be a file that was lost before (`objects_missing_<n>`, step 5). The line before shows how many were missing then |
| `objects_wrong_size_<n>` | A file with another size than its row says | Yes, for the same reason |
| `objects_without_row_<n>` | A file in `vault` that no row names, in no state | No. It can be a deleted document. Nobody has its key |
| `sessions_there_<n>`, `unlock_checks_there_<n>` | A row in `session.vault_session` or `session.unlock_check`, also an ended one. Both tables are `UNLOGGED` and in no dump, so somebody was here after the restore | No |
| `entries_not_valid_<n>` | A file below `deleted/` that is no entry. The next restore would stop at it | No |
| `deleted_there_<n>` | An entry of the list names something that is there: a document, an upload with its file, a data key, a vault or a login that no task deletes. For an unlock method: it is there without its task, so it would work and nobody would know it | No |
| `logins_wait_<n>` | The login or the user of a deleted account is there, and its task still runs. Keycloak can be away for some minutes | Yes: the service goes on by itself, and who logs in sees only that the account closes |
| `vaults_closed_<n>` | An `ACTIVE` vault that nobody can open (below) | Yes: the fault can be older than the backup |

- It looks at each entry of the list of now. This is the confirmed list, and the entries that the service wrote when it deleted.
- The bucket is read before and after the rows, and a file counts only when both lists agree. The service can delete an old file in this moment.
- The numbers of users, vaults, uploads, documents and files are words for the person. No number is a stop of its own: nobody knows the right one, and each difference between rows and files has its own code.

**A vault that nobody can open.** The service never makes one, and a dump is one moment of the database. So such a vault comes from a fault or a person in the old database, and the restore brings it back as it was. The check names the vault with the first reason that fits:

| Reason | What is missing |
|---|---|
| `no_method` | No method is `ACTIVE` with the epoch of the vault |
| `no_content_key` | The data key of the vault content, which each unlock tests (01, section 6.2) |
| `no_old_key` | A key change runs, and the old vault key is not there (01, section 6.2, third test) |
| `no_login` | The restored Keycloak has no login for the owner |

- **What it cannot see:** a changed public key, sealed key or check value. Only the vault key shows this, so the person gets `method_list_damaged` at the first unlock.
- **The same for a single record:** the check does not see a document, an upload or a file whose data key is missing, and no file that has the right size and a changed content. Such a record does not open. The person sees this when the record is opened.
- **Only old methods are no stop.** Such a vault opens: when each `ACTIVE` method is on the delete list, all of them work (01, section 6.2). The line `old_method vault <id> works` says it, and `refused` stands for a vault in which another method works. The operator tells these persons (R05, section 8).

**The entry `restore_test`.** With `--real` the last step of a good check writes it, also after a yes of the owner. After a stop nothing is written.

- `endedAt` is the time of the check. `seconds` counts from the first start of `restore.sh database --real` whose dump was loaded. This time stands in the comment of both databases (`began`), so more starts, pauses and a stop do not make it shorter. Not in it: the steps 1 and 2, each look before, and a first start that loaded nothing. Add them for the target of 8 hours.
- **The first good check of a restore counts.** A later one writes nothing (`restore_test was written before`). Else a start of the script after months would give a new date without a restore, and the alarm "Restore test old" would be silent.
- All other entries stay as they are. A status file that the script cannot read, or that has another form, stays too (`status_not_read`). S3 has no lock for it, so the backup jobs stay off until step 11. If one runs all the same, the worst end is an older entry of the job: then the alarm comes too early and not too late.
- **Who reads it today:** the backup job, which keeps it, and persons. The service does not read the status file yet, so neither the alarm nor the operator page exists for it. **The entry is in the bucket of the restored system.** A test on another machine does not change the one of the live system, and a person must not copy it by hand without the same care.

Limits that the owner must know:

- Work of the last hours is lost. The page after a restore says from which time the data is.
- A vault code or recovery key that was replaced after the backup is on the delete list, so the old one is refused while the other method works. The new one is not in the backup and does not work either. The user unlocks with the other method (NFR-54; 01, section 6.2).
- **An account that was really deleted after the backup comes back with the restore,** with its keys and its login. Only the delete list knows that it must be gone. Step 8 deletes it again, also when its deletion was still planned in the backup and the script took this back. If its entry is missing in the list, it stays, and only the comparison with the old database finds it (step 7).
- **The service is ready before the login of such an account is gone.** Its keys, files and rows are gone then. The login waits until Keycloak answers, and the log says `account_login_not_deleted` until then.
- **Who replaced both the vault code and the recovery key after the backup gets both old ones back, and they work.** Nothing else opens this vault. The access log has `OLD_METHOD_USED` at each use. The user must replace them again, and can do this only with the flag `key-change`. `after_restore_left_out` in the log has the number of old methods on the delete list, also of the refused ones.
- **Who replaced one of them and does not have the other one any more cannot open the vault.** The papers are not lost: see R05, section 8.
- The order of the steps 6, 7 and 8 matters for it. First the script takes back what was only planned. Then the service makes a new task for each account of the confirmed list, and the old task is not in its way (02, section 14.3).
- A password that was changed in Keycloak after the backup is old again.
- An index that does not match is refused and built again (part 05).

A restore of **one** user or one document is not offered. The export (FR-09) is the tool of the user for this.

---

## 22. Update

Versions of the app, one instance, short stop (about 1 to 2 minutes, T).

1. Read the release notes: migration yes or no, new required values, change of a data format.
2. `ci/release-verify.sh <folder> <public key> --running <release.json of the running version>`: signature, form, hashes, version and the class of the way back (part 11, section 11.2).
3. Run the backup job by hand, wait for the good end.
4. Set the runner to 0. Running units may end; the lease time is the maximum wait. Or skip the wait: jobs go back to the queue.
5. `helm upgrade --atomic`. `Recreate` stops the old `vault-service`: it saves the index, then ends. The init container migrates. The new one starts.
6. Runner back to 1. Check the operator page and one `TEST-` job.

- Vault sessions stay in the database (state `DORMANT`) and open again with the next request. PostgreSQL itself may restart in a planned way without loss of the unlogged tables; after a crash they are empty, and users unlock again.
- From the first real document on, each migration works with the running and the next version (part 02, section 15).
- **Way back:** by the class of part 11, section 11.6. After a migration that only adds something, the older version starts again. After one that removes or changes something: fix forward, or restore. So such a migration comes one release later than the code that stops using the old form.
- Until the first real document is stored, migrations may be rewritten (README 5). `docs/UNVERIFIED.md` and `AGENTS.md` name the day when this ended.
- Locked content never changes in a migration (NFR-56).
- PostgreSQL and Keycloak: minor versions in the normal way. A new main version of PostgreSQL uses dump and restore, which is also a restore test. Keycloak changes its database by itself; make a backup first.
- Quarkus: plan the move to a Quarkus 4 LTS version before 30.09.2027.
- Monthly: read the changes of code-spire in the files that we copied (section 25).

---

## 23. Release

Version `0.N.P` until the gate step. Tag `vX.Y.Z`. The version is in `/api/public-config`, from a mounted file. An image knows only its commit, which is in its label and in the start log (part 11, sections 9.1 and 11.4).

| Step of `release.yml` | By hand (dry run) | Tag |
|---|---|---|
| 1. The tag is on `master`, and all `gate` checks of this commit are green | yes | yes |
| 2. Changelog has a section for this version | yes | yes |
| 3. Build all images new, without cache | yes | yes |
| 4. Scan, SBOM, image rules | yes | yes |
| 5. Stack test, browser test, restore test on exactly these images | yes | yes |
| 6. Write `release.json`: image names, digests, versions of schema, formats and pack | shown | release file |
| 7. Push to the registry by digest | no | yes, public packages (D16) |
| 8. Sign the digests and `release.json` | no | yes |
| 9. GitHub release with notes, SBOM, `release.json`. **No image file** | no | yes |

- **Local test:** a local stack may use images that were built on the same machine. Two builds of the same commit are not always equal, because system packages change; so digests of CI and of the machine can differ. A stage uses only released digests.
- **Signature:** `ssh-keygen -Y sign` with an own Ed25519 key (part 11, section 9.5). Nothing goes into a public list. The private key is in the GitHub environment `release`, which needs the approval of the owner.
- **A signature that nobody checks protects nothing.** `ci/release-verify.sh` runs before each deployment. From the gate step, the cluster refuses unsigned images with an admission tool; which tool: not verified.
- Architecture: `linux/amd64` only, until a target needs another one.
- Changelog: from the first deployed version. One small file per change in `changelog.d/`, joined at the release. It is also the change record for ISO control 8.32.

---

## 24. Runbooks and policies

`docs/runbooks/`, one page each. Public text: no host name, no address, no private process.

| No. | Title | When |
|---|---|---|
| R01 | Service down, slow or full | Alarm |
| R02 | Backup failed or old | Alarm |
| R03 | Restore, and quarterly restore test | Fault, each quarter |
| R04 | Jobs stuck, runner lost, signatures old | Alarm |
| R05 | Deletion late; account deletion without login; delete list and old unlock methods after a restore; false entry of the delete list | Alarm, request |
| R06 | Leak of a secret, security alarm, data breach. Includes the report to the FDPIC (NFR-34) with a contact list kept outside the repository | Alarm, report |
| R07 | Certificates and yearly change of secrets | Alarm, yearly |
| R08 | New node or new cluster | Set-up |
| R09 | New user, lost second factor | Request |
| R10 | Update and way back | Each release |
| R11 | A key change has stopped or does not end | Alarm |
| `release.md` | Make a release, repair in a hurry, new release key (part 11, section 10) | Each release |

R09 warns: a reset of the login never opens a vault, and an operator must not ask for a vault code or a recovery key.

`docs/policies/`, short pages for compliance.md 6.5: access, keys, development, suppliers, incidents, backup, deletion, risk list. Step 2a makes the folder with one page: which control is where, who owns it, what proves it.

---

## 25. Reuse from code-spire

Source: [code-spire](https://github.com/artyomsv/code-spire), commit `992eb3a`. Copied and adapted (TD7). `NOTICE` gets one line per copied file: source path, commit. Before the copy, the author history of the file is checked on a full clone.

| Take | From | Change |
|---|---|---|
| Test tiers, Docker lock for tests | root `build.gradle.kts` | Moved into a convention plugin; other modules |
| Forced versions with a reason | same | Date and age test added |
| Workflow patterns: pinned actions, `changes` and `gate` jobs, kind clusters with and without rules | `.github/workflows/ci.yml`, `manifests.yml` | Fewer jobs, scripts in `ci/` |
| Semgrep gate for new findings | `semgrep.yml` | Script; report to the Security tab only while public |
| CodeQL with a manual Java build, Gradle cache off | `codeql.yml` | Smaller |
| Image layers, package update argument | `Dockerfile` | One build stage, digests, read-only files |
| nginx: names found at request time, headers on one level, buffers for the login cookie | `spire-ui/nginx/default.conf.template` | No buffering, security headers, required host, TLS to the service |
| Compose habits: `:?`, health order, socket only in a profile | `deploy/compose.yml` | TLS, secret files, internal networks |
| Sandbox namespace, quota, role of the runner | `deploy/helm/spire/templates/run-namespace.yaml`, `run-worker-rbac.yaml` | Fewer rights, admission policy |
| Rule test with self-test | `deploy/helm/spire/tests/render.sh` | Rules of 14.6, here in `ci/test-chart.sh` |
| Realm template test | `spire-arch`, `ProductionRealmTemplateIsSafeTest` | One template |
| Changelog tool, release with a dry run | `tools/changelog`, `release.yml` | Later |

Not taken: kustomize and rendered manifests, multi-architecture builds, automatic merge of updates, the switch for a mode without login.

---

## 26. Not verified, and open

| Point | How to close it |
|---|---|
| GitHub Actions, Dependabot, CodeQL and scanners with a SHA-256 repository | Slice B01 |
| `jlink` base image for Java 25 | Slice B06 |
| Browser with a local CA. Chromium in CI trusts it (`ci/test-browser-frame.sh`). Open: a password app on such a page ([record](../spikes/spike-1-vault-code.md)) | Spike 1, slice B08 |
| SeaweedFS: TLS, versioning and object lock work (`ci/test-local-stack.sh`). Open: object lock at the final host of the storage | Before the gate |
| Quarkus: reload of certificates, metric labels for unknown paths | Slices B09, B12 |
| PostgreSQL gives up the instance lock of a dead computer after about 25 s, and the old instance stops before that (section 13). The settings are sent, but no test cuts the network | Two pods on two nodes, slice B14 |
| The steps for Windows from the first to the last: the build in WSL 2, and a browser with the local CA. The stack itself works on Docker Desktop, tried by hand on 25.12.2026 | Follow the steps by hand on Windows |
| Core dump limit 1 in a pod, and no dump on the host after the crash of a Java process (section 13) | E02-13 |
| The chart on k3s and with gVisor: the network rules, the start of all pods, the way in with TLS passed through. Kind with its own network is tested (`ci/test-cluster.sh`). Also open: `vault-service` trusts only the pods of `web-proxy`, a back-channel logout in a cluster | E36-10, E17-29, first stage |
| Signature job with `freshclam` and `sigtool` (section 14.4). Loading and checking work in the trial with ClamAV 1.4.6, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51490953600)). Open: ClamAV 1.4.7, the answer 429 of the servers | Slice B17 |
| `age` and `rclone` as a stream without a disk file: works (`ci/dump-stream-cases.sh`, `ci/backup-cases.sh`), also with the real tables of Keycloak (`BackupCopyTest`). Open: the real backup place, the copy of more than about 100 objects | Slice B15 |
| GitHub rules and prices for a private repository | Before the change |
| Admission tool for signed images; signature volume on several nodes; passing TLS through the ingress of the chosen host | Before D10 |

---

## 27. Build slices

Each slice is one small pull request. "Needs" names slices of this part, or a part of the specification.

| No. | Slice | Needs | Acceptance check |
|---|---|---|---|
| B01 | One empty workflow with checkout, gitleaks, Semgrep baseline and Dependabot in the SHA-256 repository | - | Each tool runs or has a written second way; the result is in `docs/UNVERIFIED.md` |
| B02 | Gradle skeleton: wrapper with hash, catalogue, `build-logic`, Spotless, Error Prone, one empty module `vault-crypto` | B01 | A wrong format and a compiler warning each fail CI; a changed dependency hash fails |
| B03 | `arch` module with file reader, tier test, top-level names, version test | B02 | Each rule has a self-test that finds a planted fault |
| B04 | `ci.yml` with composite actions and `gate` | B02 | A failing fast test turns `gate` red; a skipped job does not leave it open |
| B05 | `security.yml`: secrets with own rules, file guard, dependencies, workflows, licences; local hook | B01 | A planted `TEST-` file with an AHV-like number outside the exception fails; an exception past its date fails |
| B06 | Java image build with bake file, start options, image rules, Trivy | B02 | `vault-service` image with only a health path runs with a read-only root and without root rights; a debug option is refused |
| B07 | `web` image: static page, headers, proxy to a test service | B06 | Header test on `/`, a hashed file, 404 and `/api`; a 50 MB body creates no file in the container |
| B08 | Local stack: CA, secrets script, PostgreSQL, SeaweedFS, networks | B06, B07 | `up` works on a clean machine; no port listens outside `127.0.0.1`; PostgreSQL refuses a connection without TLS |
| B09 | `db-init`, `migrate`, start-up checks 1 to 11, instance lock | B08, part 02 | A second instance waits; an owner role for the app stops the start |
| B10 | Keycloak with the realm template and its test | B08 | Login of `TEST-user-1` with a second factor through a small test client; no user or secret in the file. Slice K15 of part 01 proves the back-channel logout |
| B11 | `SafeLog`, log handler for libraries, PostgreSQL log settings | B09 | A planted exception with `CANARY-` text in its message leaves no trace in any log |
| B12 | Metrics and operator data | B11, part 03 | Unknown paths give `UNKNOWN`; the three paths refuse a user without the role |
| B13 | `images.yml` with stack test. Slice Q06 of part 10 adds the short browser path | B07 to B10, part 01 (K06) | A pull request that breaks the login turns `gate` red; no image is an artifact |
| B14 | Chart: namespaces, default-deny, `web`, `vault-service`, bundled data services, `ci/test-chart.sh` | B09 | Self-test finds each broken rule; install on kind is ready; a forbidden path is blocked, a permitted one answers |
| B15 | Backup job with order, `age`, retention and status file | B08, B14 | Backup of a `TEST-` stack; a dump holds no session row; a request makes one extra dump, and no request makes none; time moved by 35 days leaves no old file |
| B16 | Restore script, delete list at start, restore test in `nightly.yml` | B15, parts 02 and 05 | A document deleted after the backup is not there after the restore; a replaced method is refused while the other one works, and no key change starts (01, section 6.2); consents are ended |
| B17 | Runner, sandbox namespace, role, signature job in the chart; `cluster.yml` | B14, part 04 (slices 10 and 18) | `SCAN` job runs on kind; the runner refuses the cluster without network rules |
| B18 | Alarm rules with a rule test; runbooks R01 to R10 | B12, B16 | Each alarm fires in a test with sample numbers and names an existing runbook |
| B19 | `release.yml` as a dry run; `release.json`; update and way back on kind | B13, B14, B16 | Update keeps a `DORMANT` session usable; no push happens |
| B20 | Gate step: signing with check at deployment, admission policy, write-once log copy, alarm channel | B17 to B19, D10 | An unsigned image and a changed command are refused; a log copy cannot be deleted before its time |
