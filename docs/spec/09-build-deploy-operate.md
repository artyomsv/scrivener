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

| Topic                                                              | Rule                                                                                                                                                 |
| ------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| Tools with an own Git library                                      | They may not know SHA-256 repositories. Example: tools on JGit. Not verified. So no Gradle plugin reads Git, and Spotless does not use `ratchetFrom` |
| Version in the build                                               | It comes in as `-PdocvaultVersion`, never from a Git plugin                                                                                          |
| Short commit ID                                                    | The first 12 characters. No script expects a length of 40                                                                                            |
| Actions of other projects                                          | Still pinned to the 40-character commit ID of _their_ repository                                                                                     |
| `actions/checkout`, Dependabot, CodeQL, Semgrep baseline, gitleaks | Not verified with a SHA-256 repository. Slice B01 tests them first. If a tool fails, its check runs on a plain file export (`git archive`)           |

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
aws-sdk = "2.61.1"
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

Each entry has a reason and a date. T-ARC-17 fails when one of them is missing, and when an entry is older than 180 days (T): then a person checks if Quarkus already has a newer version, because an old force later keeps the version _down_. T-ARC-17 also fails when a library of the catalogue is in the lock files only with another version: the BOM of Quarkus and an old force win over the catalogue without a message.

The list is for the modules. A library that only the plugins of `build-logic` load gets its newer version from a constraint in `build-logic/build.gradle.kts`. A constraint never keeps a version down.

### 3.3 Convention plugins

| Plugin                     | Used by                                                                                                                               | Content                                                                                                                      |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------- |
| `docvault.java-base`       | all Java modules                                                                                                                      | Toolchain 25, UTF-8, `-Xlint:all -Werror`, Error Prone, Spotless, locking, repeatable archives (no time stamps, fixed order) |
| `docvault.java-library`    | `vault-crypto`, `job-contract`, `pack-api`, `pack-ch-zh-tax`, `text-index`, `sandbox-api`, `sandbox-docker`, `sandbox-k8s`, `fake-ai` | `java-library`, `api` and `implementation` kept apart                                                                        |
| `docvault.java-program`    | `gateway`, `agent`, `sandbox-probe`                                                                                                   | `application`, `installDist`, fixed start options                                                                            |
| `docvault.quarkus-service` | `vault-service`, `sandbox-runner`                                                                                                     | Quarkus BOM, Quarkus plugin, no Dev Services for Keycloak, test profile                                                      |
| `docvault.test-tier`       | all modules with tests                                                                                                                | Tier of the module, JUnit, the annotation `@Covers` of `arch`, report path, `failOnNoDiscoveredTests`                        |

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

| Task             | Rule                                                                         | Needs         |
| ---------------- | ---------------------------------------------------------------------------- | ------------- |
| `testFast`       | The test starts nothing                                                      | JVM           |
| `testServices`   | The test starts what it needs (Testcontainers, containers of the Docker arm) | Docker        |
| `testKubernetes` | The test gets a cluster                                                      | kind          |
| `testStack`      | The test gets a running stack                                                | compose stack |

A module names its tier. Test T-ARC-16 fails if a module with tests has none. `build-logic` makes the tiers and cannot use them; `:build-logic:check` runs its tests. Tests that create containers themselves share one Gradle build service with `maxParallelUsages = 1`, so that they do not disturb each other.

---

## 4. Code style

| Language                              | Format                                                                                                         | Static checks                                                            |
| ------------------------------------- | -------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------ |
| Java                                  | google-java-format in AOSP style (4 spaces) through Spotless. Support for Java 25: check when the build starts | `-Xlint:all -Werror`, Error Prone                                        |
| Kotlin of `build-logic`               | ktfmt in Google style (2 spaces) through Spotless                                                              | Warnings are errors                                                      |
| TypeScript, CSS, JSON, YAML, Markdown | Prettier, 2 spaces                                                                                             | ESLint with rules for types, React hooks and accessibility; `tsc` strict |
| Python                                | Ruff format                                                                                                    | Ruff lint, mypy strict (T)                                               |
| Shell                                 | `shfmt`, 2 spaces                                                                                              | ShellCheck                                                               |
| SQL                                   | by hand: one clause per line                                                                                   | Migration test against PostgreSQL                                        |
| Dockerfile, workflows, chart          | -                                                                                                              | hadolint, actionlint, zizmor, kubeconform                                |

Two things are not checked by Prettier: `design/`, which is a reference, and Markdown, until one own pull request formats all pages at once.

Rules that a tool or `arch` checks:

- No `var` in Java. No Lombok. Explicit types (T-ARC-31).
- A class has max 300 lines, a method max 40 lines (T), counted from the line of its name to its last bracket (T-ARC-32). An exception is a line in a list with a reason. An exception that is not used any more fails.
- No boolean parameter that switches a mode in public methods (T-ARC-33). The rule reports each boolean parameter; one that is only a value gets an exception.
- Text comments say _why_, in simple English.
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

| Workflow               | Trigger                                                                                   | Jobs                                                                                                                                                                                                 | Time limit (T)                    |
| ---------------------- | ----------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------- |
| `ci.yml`               | pull request, push to `master`, nightly, by hand                                          | `static`, `self-tests-checks`, `self-tests-runs`, `self-tests-release`, `java-fast`, `java-services`, `java-services-parts`, `dependency-files`, `local-init`, `ui`, `docproc`, `build-test`, `gate` | 20 min, `dependency-files` 25 min |
| `security.yml`         | pull request, push to `master`, weekly                                                    | one job, `security gate`, with one step per scan (part 11, section 4.2)                                                                                                                              | 10 min                            |
| `codeql.yml`           | at night, if `master` changed; only while the repository is public (part 11, section 4.8) | `plan`, `analyze` for each language                                                                                                                                                                  | 30 min                            |
| `images.yml`           | pull request, push to `master`, nightly, by hand                                          | `image-checks`, `browser-set`, `component-page`, `changes`, `browser-repeat`, `images gate` (part 11, section 4.3). From E35-06 on `master`: `build`, `scan`, `stack`, `candidate`                   | 20 min                            |
| `cluster.yml`          | pull request (filter: chart, foreign images, tools)                                       | one job, `cluster gate` (part 11, section 4.5). `kind-cilium` and `kind-open` run in `nightly.yml` from E17-28                                                                                       | 45 min                            |
| `nightly.yml`          | nightly, by hand                                                                          | `commit`, `browser-full`, `stack-full`, `image-rescan`, `signatures`, `result`; later `restore`, `size-and-speed`, `alarm` (part 11, section 4.6)                                                    | 120 min                           |
| `watch.yml`            | daily                                                                                     | `watch`: looks at the other workflows (part 11, section 4.7)                                                                                                                                         | 10 min                            |
| `pipeline-numbers.yml` | each Monday                                                                               | `numbers`: writes the numbers of the pipeline (part 11, section 14)                                                                                                                                  | 10 min                            |
| `foreign-scan.yml`     | each Wednesday                                                                            | `scan`, `issue`: known faults in the images of other makers (section 6; part 11, section 4.13)                                                                                                       | 15 min                            |
| `official-samples.yml` | pull request that changes the list or its script, weekly, by hand                         | `test`, `load`: the files of the tax offices (part 11, section 4.11)                                                                                                                                 | 15 min                            |
| `ai-quality.yml`       | by hand, `master` only                                                                    | `official-samples`                                                                                                                                                                                   | 120 min                           |
| `release.yml`          | by hand (always a dry run), tag `v*`                                                      | section 23                                                                                                                                                                                           | 60 min                            |

The green run of a pull request is the proof of its tree. The night run of `ci.yml` and `images.yml` on `master`, with all jobs, is the second net (part 11, section 4.1).

**`ci.yml`**

| Job                                                          | Runs                                                                                                                                                                                                           | Fails when                                                                                                                                                                                                                                                                                       |
| ------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `static`                                                     | `ci/format.sh`, `ci/lint.sh`, `ci/wrapper-check.sh`, `ci/migration-check.sh`, `ci/test-job-scripts.sh`, `ci/self-tests.mjs`                                                                                    | Format, lint, changed wrapper, a planted fault in the job filter or the gate that is not found, a self-test without a job                                                                                                                                                                        |
| `self-tests-checks`, `self-tests-runs`, `self-tests-release` | The other self-tests `ci/test-*.sh`, `ci/*.test.mjs` and `tools/*/test/` (those of the scans are in `security.yml`; part 11, section 4.1)                                                                      | A planted fault that is not found                                                                                                                                                                                                                                                                |
| `java-fast`                                                  | `./gradlew build`, which runs `testFast` with `arch`; the tests of `build-logic`; `ci/openapi-check.sh`; `ci/gradle-base-check.sh`                                                                             | Test, compiler warning, an OpenAPI file that is not the one that the code makes, other bytes in a second build, a fast test that needs Docker                                                                                                                                                    |
| `java-services`                                              | `./gradlew testServices` in three parts at the same time (part 11, section 4.1)                                                                                                                                | Test. Reports are uploaded also after a failure                                                                                                                                                                                                                                                  |
| `java-services-parts`                                        | `ci/java-services.mjs compare`                                                                                                                                                                                 | A compiled test class ran in no part or in more than one, or a part has no test                                                                                                                                                                                                                  |
| `dependency-files`                                           | `ci/dependency-files.sh check`, `ci/gradle-base-check.sh dependencies`                                                                                                                                         | A hash or lock file is not the one that the command writes, or a planted wrong hash or missing entry stops nothing                                                                                                                                                                               |
| `local-init`                                                 | `ci/test-local-init.sh` on Linux and in Git Bash. On Linux also `ci/test-local-stack.sh`, `ci/test-keycloak-realm.sh` and `ci/test-stack.sh`, which runs `testStack`, in three parts (`ci/local-parts.list`)   | `deploy/local/init.sh` changes an existing file, prints a secret or makes a wrong certificate. The stack breaks a rule of section 10. A client takes a wrong certificate. Keycloak does not take a setting of the realm template, or a login works without the second factor. A log names a user |
| `ui`                                                         | `npm ci`, type check, ESLint, Vitest, production build, size check, `ci/test-browser-frame.sh`                                                                                                                 | A file is over its budget in part 08, section 20, or a listener of the browser tests misses a planted fault                                                                                                                                                                                      |
| `docproc`                                                    | Install from `requirements.txt` and `dev/requirements.txt` with hashes, Ruff, mypy, pytest. It first plants a package without a hash, a format error, a fault of Ruff and a type error, and each must be found | Test, or empty OCR language                                                                                                                                                                                                                                                                      |
| `build-test`                                                 | `ci/test-build.sh`                                                                                                                                                                                             | The build reads a document, takes a wrong JDK or Node, or does its work two times                                                                                                                                                                                                                |

**`images.yml`**

Four jobs with images, `image-checks`, `browser-set`, `component-page` and `browser-repeat` (part 11, section 4.3). Each one, and each part of `browser-set` and `browser-repeat`, builds the images itself, so no image leaves its machine. This follows rule 4 of section 1. The job `images gate` reads the results of all four, and of `changes`. It also compares the names of the browser tests that the two parts of `browser-set` ran.

1. Build: `ci/build.sh` builds all own images for `linux/amd64`. No push.
2. Rules and scan: `ci/image-scan.sh` (section 6), and `ci/image-rules.sh`: user is not root, no file with the rights of its owner or group (setuid, setgid) and none that all can write, no shell in `agent`, `gateway` and `docproc`, no package manager and no network tools in `docproc`, start options of section 7.3, labels, licence files, no file and no variable with a secret, also in a layer below. Compilers count as network tools. The self-test `ci/test-image-rules.sh` plants a fault for each rule (T-OPS-09).
3. Start: `ci/test-images.sh` starts `vault-service` with a database and its command `migrate`, `ci/test-web.sh` starts `web`, and `ci/test-web-proxy.sh` starts it with a small test service behind it.
4. Browser: `ci/component-page.sh` in its own job, and in the two parts of `browser-set`, `ci/browser-set.sh` starts the local stack and runs the browser tests `@pr`. Later one path: login, first run, upload, read, lock, unlock.
5. Marker search: `ci/search-stack.sh` makes a backup of this stack and searches it (part 10, section 7.2). Then it stops the stack and searches its logs and disks (part 10, section 8).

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

| Part                                       | Public             | Private                           | What stays without a paid plan                                                         |
| ------------------------------------------ | ------------------ | --------------------------------- | -------------------------------------------------------------------------------------- |
| Runners                                    | free, 4 CPU, 16 GB | paid minutes, 2 CPU, 8 GB         | Same workflows, longer time limits; `java-services` and `images` get one Gradle worker |
| CodeQL and the Security tab                | free               | needs GitHub Code Security        | `codeql.yml` stops. Semgrep, Error Prone and Ruff stay as gates                        |
| GitHub secret scanning and push protection | free               | needs GitHub Secret Protection    | gitleaks in the hook and in CI                                                         |
| Dependency review action                   | free               | paid                              | `osv-scanner` on the lock files                                                        |
| Required checks, branch rules              | available          | depends on the plan, not verified | `ci/merge-check.sh` reads the check results before a merge                             |

`ci/private-mode-check.sh` runs in `security.yml` today. It fails if a gate exists only as a GitHub function: each required check must have a script in `ci/`. The list is `ci/required-checks` (part 11, section 12).

---

## 6. Security scans

| Scan                   | Script                                | Tool                                                                                                                                                                                                   | Blocks when                                                                                                                                                                                                                                                          | Exceptions                                                                                                     |
| ---------------------- | ------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| Secrets                | `ci/secret-scan.sh`                   | gitleaks binary, full history                                                                                                                                                                          | any finding                                                                                                                                                                                                                                                          | `.gitleaks.toml`, by exact value with a reason. No path is excluded, also not Markdown                         |
| Private data           | same                                  | own gitleaks rules: Swiss AHV number (`756.` form), Swiss IBAN, form of the vault code and of the recovery key (part 01), private key blocks. The form counts: gitleaks cannot calculate a check digit | any finding                                                                                                                                                                                                                                                          | Only values that start with `TEST-` or `CANARY-`, and the published examples of part 01, section 7.1           |
| File types             | `ci/file-guard.sh`                    | shell                                                                                                                                                                                                  | document or image outside the permitted folders; file over 5 MB                                                                                                                                                                                                      | list in the script                                                                                             |
| Own code               | `ci/semgrep.sh`                       | Semgrep, image by digest, rule sets `p/default` and `p/secrets`, own rules in `ci/semgrep/`, metrics off                                                                                               | a finding that the change brings in (`--baseline-commit`). The weekly run shows all and stays green. In a pull request also a comment without rule ID or reason                                                                                                      | comment `nosemgrep: <rule ID> <reason>`                                                                        |
| Dependencies           | `ci/dependency-scan.sh`               | osv-scanner on Gradle lock files, `package-lock.json`, `requirements.lock`, `requirements.txt`. `ci/lock-packages.sh` reads them, also those of the build itself                                       | HIGH or CRITICAL with a fixed version, and malware (`MAL-`), which has neither a number nor a fixed version                                                                                                                                                          | `ci/exceptions/dependencies.yaml`                                                                              |
| Images                 | `ci/image-scan.sh`                    | Trivy, exit code 1                                                                                                                                                                                     | HIGH or CRITICAL with a fixed version. It stops the candidate and the release, not the merge: there, `ci/image-scan.sh warn` makes a finding a warning. A database that does not load, a scan that stops, a missing parts list and a bad exception are red there too | `ci/exceptions/images.yaml`                                                                                    |
| Images of other makers | `ci/image-scan.sh foreign`, each week | Trivy on each row `foreign` of `ci/image-programs`, by the digest of `deploy/images.lock`                                                                                                              | no finding, because often only the maker can repair it. A finding (HIGH or CRITICAL with a fixed version) is a line in the issue "Faults in foreign images". Red is a scan that did not run, a planted old version that it does not find, and a bad exception        | `ci/exceptions/foreign-images.yaml`                                                                            |
| Workflows              | `ci/workflow-lint.sh`                 | actionlint, zizmor, own rules in `ci/workflow-rules.jq`; in all scripts: a login to a registry, except in the files of a short list                                                                    | any finding                                                                                                                                                                                                                                                          | zizmor: comment with reason beside the line. The own rules have none, and a settings file of a tool is refused |
| Licences               | `ci/licence-check.sh`                 | osv-scanner and deps.dev for Java, npm and Python; later the list of the models                                                                                                                        | a licence that is not in `ci/licences/permitted`, or a library without a known licence                                                                                                                                                                               | `ci/exceptions/licences.yaml`                                                                                  |
| Chart                  | `ci/test-chart.sh`, Trivy config scan | -                                                                                                                                                                                                      | rule of section 14.6                                                                                                                                                                                                                                                 | comment in the chart                                                                                           |

**Exceptions have an end date**, max 90 days (T). Only an exception of the secret scan has none, because the value stays in the history:

```yaml
- id: TEST-ADVISORY-0000
  where: vault-service
  reason: not reachable, the class is not on the path
  until: 1970-01-01
```

`id` is the ID of the finding, for a library also its CVE. `where` is the folder of the lock file, `.` for the top level; for an image it is the name of the image. For an image, `<id>@<version>` is an exception for this version only: the next version is checked again. An entry after its date, or an entry that no scan uses, fails the check. All files in `ci/exceptions/` have this form, and `ci/check-exceptions.sh` reads them.

**Licences.** `ci/licences/permitted` has two kinds of rows: `image` for a library that may be in an image, `build` for one that only builds or tests. A lawyer checks the rows for copyleft before the launch. A library is in an image when it is on the `runtimeClasspath` of a module, in `docproc/requirements.txt`, or in `ui/package-lock.json` and not only for development. `arch`, `stack-tests`, `fake-ai` and `build-logic` are in no image. When deps.dev cannot name a licence, a person reads it and adds a row with the address to `ci/licences/known`; a row that nothing needs fails. The script also writes one text for each Java and npm library of the images to `build/licences`, and a library without a text fails. It loads them from Maven Central, or from the mirror of Maven Central at Google when that is busy, and compares each with the hash in Git. Python packages bring their texts in their installed folder. `docproc.Dockerfile` adds the text of one that brings none, and `ci/test-images.sh` looks at each.

**Lists for each build:** SBOM (CycloneDX) per image, which `ci/image-scan.sh` writes to `build/sbom/<image>.cdx.json`. `ci/image-scan.sh sbom <file>...` scans such lists with the database of today instead of the images. A program that came into an image without a package, for example Python or Java, is invisible for the scanner. It is a row in `ci/image-programs`: the scan reads its version from `deploy/images.lock` and adds it to the parts list. An image with Java or Python without its row stops the scan, and so does a base with one of them that no image uses. Also `docproc/models.lock` with name, version, source, SHA-256 and licence of each model file (NFR-63).

**Images of other makers** are the ones that the local stack or the chart starts and that we do not build: PostgreSQL, SeaweedFS, Keycloak and ClamAV, which loads the signatures. T-ARC-49 is red for such an image without a row `foreign` in `ci/image-programs`. Their main program can have no package that the scanner knows. So the row names it, and the scan looks up the version of the image. The list of faults that the scanner uses for such programs has no ClamAV, so its row has a `-`. For this image only its packages are scanned, and nobody sees a fault of ClamAV itself when it is no package there. The row also has an old version with a known fault. The scan must find this fault first, or it is red: a program with a new name in the database would else look like one without a fault. The issue holds only public facts: name and version of the image, part, ID of the fault, repaired version. From the first real papers on, an open CRITICAL finding stops a release. This is not built yet: `ci/release-check.sh` does not ask for it.

**Dependabot:** Gradle, npm (`ui`, `e2e`), pip (`docproc`, `docproc/dev`), GitHub Actions, and Docker for **each** folder with a Dockerfile. Waiting time 7 days; security updates do not wait. Test T-ARC-18 compares the folder list with the repository. No automatic merge. `deploy/images.lock` is checked weekly by `ci/image-updates.sh`, which prints newer digests: of the same version when it was built again, and of the newest version with the same first number. It changes no file.

---

## 7. Images

### 7.1 List

| Image            | Final base                                                                                         | User  | Shell                                                                                                             | Writable                     |
| ---------------- | -------------------------------------------------------------------------------------------------- | ----- | ----------------------------------------------------------------------------------------------------------------- | ---------------------------- |
| `web`            | official `nginx` 1.30 Alpine, slim                                                                 | 101   | yes (start script)                                                                                                | `/tmp` in memory             |
| `vault-service`  | Temurin 25 JRE, Alpine                                                                             | 10010 | yes                                                                                                               | `/tmp` in memory, 64 MB (T)  |
| `sandbox-runner` | same                                                                                               | 10011 | yes                                                                                                               | `/tmp` in memory, 64 MB (T)  |
| `gateway`        | small image with glibc, CA files and an own Java runtime from `jlink`. Also holds `sandbox-probe`  | 10002 | **no**                                                                                                            | `/tmp` in memory, 16 MiB (T) |
| `agent`          | same base as `gateway`                                                                             | 10001 | **no**                                                                                                            | `/work`, `/tmp` in memory    |
| `docproc`        | empty; only the files that the program needs, taken from Python slim. Content: part 04, section 20 | 10001 | **no**; also no package manager, no program curl, wget or git, no compiler. ClamAV is only the program `clamscan` | `/work`, `/tmp` in memory    |
| `ops-tools`      | PostgreSQL 18 client, `rclone`, `age`                                                              | 10012 | yes                                                                                                               | `/tmp` in memory             |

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

| Connection                              | Certificate of           | Local                              | Kubernetes                           |
| --------------------------------------- | ------------------------ | ---------------------------------- | ------------------------------------ |
| Browser -> `web`                        | app host                 | Local CA                           | cert-manager, public CA              |
| Browser -> Keycloak                     | Keycloak host            | Local CA                           | cert-manager, public CA              |
| `web` -> `vault-service` 8443           | `vault-service`          | Local CA, `web` checks name and CA | Cluster CA (cert-manager), checked   |
| runner, gateway -> `vault-service` 8444 | `vault-service`          | same                               | same                                 |
| `vault-service` -> PostgreSQL           | `postgres`               | `sslmode=verify-full`              | same                                 |
| `vault-service` -> S3                   | `s3`                     | Local CA                           | Cluster CA, or public CA of the host |
| `vault-service`, runner -> Keycloak     | Keycloak                 | Local CA                           | Cluster CA                           |
| sandbox -> gateway                      | one certificate per unit | part 04                            | part 04                              |
| gateway -> AI provider                  | provider                 | public CA list of the image        | same                                 |
| Prometheus -> 9000                      | service certificate      | -                                  | Cluster CA                           |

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

| Variable                    | Content                                                                                                                                                                                                                        |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `DOCVAULT_PUBLIC_HOST`      | Host name of the app, in small letters, without a port                                                                                                                                                                         |
| `DOCVAULT_PUBLIC_HOST_PORT` | The same with the port, as the browser sends it in `Host`. Without a port if it is 443                                                                                                                                         |
| `DOCVAULT_UPSTREAM`         | Name and port of `vault-service`. `web` compares the name with the certificate. Local: `vault-service.localhost:8443`. Cluster: the full name of the service, because nginx does not use the search list of `/etc/resolv.conf` |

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

| Header                         | Value                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| ------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Content-Security-Policy`      | `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:; font-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'; object-src 'none'; require-trusted-types-for 'script'`                                                                                                                                                                                                                                                           |
| `Strict-Transport-Security`    | `max-age=31536000`. For `localhost` and names below it: not set, so that other local projects still work                                                                                                                                                                                                                                                                                                                                                                                                                |
| `X-Content-Type-Options`       | `nosniff`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `Referrer-Policy`              | `no-referrer`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `Cross-Origin-Opener-Policy`   | `same-origin`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `Cross-Origin-Resource-Policy` | `same-origin`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `Permissions-Policy`           | `camera=(self), clipboard-write=(self), accelerometer=(), autoplay=(), clipboard-read=(), display-capture=(), encrypted-media=(), fullscreen=(), gamepad=(), geolocation=(), gyroscope=(), hid=(), idle-detection=(), keyboard-map=(), local-fonts=(), magnetometer=(), microphone=(), midi=(), payment=(), picture-in-picture=(), publickey-credentials-create=(), publickey-credentials-get=(), screen-wake-lock=(), serial=(), storage-access=(), sync-xhr=(), usb=(), window-management=(), xr-spatial-tracking=()` |

`Cross-Origin-Embedder-Policy` is not sent, because it only switches on functions that the app does not use (`SharedArrayBuffer`, more exact clocks), and a later worker without it would not start.

`camera` is for the QR scan, `clipboard-write` for the "Copy" buttons (part 08). All others in the list are off. A function that is not in the list keeps the default of the browser: Chromium writes a line to the console for a name that it does not know, for example for `bluetooth`. The app uses no such function.

`form-action 'self'` can block a redirect to Keycloak after a form; the login uses a normal link, so it is not affected. The form of the vault code never leaves the page: a script stops the sending and takes the code out of the field (part 08). Trusted Types works on the start page (`ci/browser-set.sh`); for the parts of React Aria see part 08, section 21. If the last directive breaks a library, it is removed in a pull request with a security note; the other directives stay.

---

## 10. Local stack

`deploy/local/compose.yml` is the only full compose file. `compose.e2e.yml` is a small overlay for the browser tests (part 11, section 7.1). All ports bind to `127.0.0.1`.

### 10.1 Services

| Service          | Image                                               | Networks                                                                    | Notes                                                                                                                                            |
| ---------------- | --------------------------------------------------- | --------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| `web`            | own                                                 | `edge`, `app` (name `web-proxy`), `identity` (name `app.localhost`)         | Port 8443. Starts after `vault-service`                                                                                                          |
| `keycloak`       | Keycloak 26.7.0, normal start mode, not `start-dev` | `edge`, `identity` (name `id.localhost`), `data`                            | Port 8444, own database `keycloak`. Starts after `db-init`. Details below                                                                        |
| `postgres`       | PostgreSQL 18                                       | `data` (name `postgres.localhost`)                                          | TLS on, a connection without TLS is refused (`deploy/postgres/pg_hba.conf`). Volume. No port on the host                                         |
| `s3`             | SeaweedFS 4.58                                      | `data` (name `s3.localhost`)                                                | TLS, a client without a key is refused. Volume. No port on the host. Details below                                                               |
| `db-init`        | `ops-tools`                                         | `data`                                                                      | `deploy/ops/db-init.sh`: databases, roles, buckets. Runs at each `up` and ends. Safe to repeat. Details below                                    |
| `migrate`        | `vault-service`, command `migrate`                  | `data`                                                                      | Runs Flyway with the owner role, then ends. Starts after `db-init`                                                                               |
| `backup`         | `ops-tools`                                         | `data`                                                                      | **Profile `backup`**, so `up` does not start it. `deploy/ops/backup.sh` (section 20.2). A person makes its public key (`deploy/local/README.md`) |
| `log-clean`      | `ops-tools`                                         | `data`                                                                      | **Profile `log-clean`**, so `up` does not start it. `deploy/ops/log-clean.sh`. Details below                                                     |
| `vault-service`  | own                                                 | `app`, `identity`, `data`, `docvault-jobs` (name `vault-service.localhost`) | Starts after `migrate`, `s3` and `keycloak`. The only proxy that it trusts is `web-proxy`                                                        |
| `sandbox-runner` | own                                                 | `identity`, `docvault-jobs`                                                 | **Profile `sandbox`**. Only service with the Docker socket                                                                                       |
| `signatures`     | ClamAV 1.4.7                                        | `edge`                                                                      | Profile `sandbox`. `deploy/signatures/signatures.sh` runs `freshclam` once a day (section 14.4). Volume `clam-signatures`. No secret, no port    |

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
- The image has no curl. The small client `deploy/keycloak/LocalClient.java` does the health check and makes a user. It trusts only the local CA.

```yaml
name: docvault

x-hard: &hard
  user: "${DOCVAULT_UID:?run init.sh}:${DOCVAULT_GID:?run init.sh}" # below
  read_only: true
  cap_drop: [ALL]
  security_opt: ["no-new-privileges:true"]
  ulimits: { core: 1 } # not 0, see part 04, 15.2
  restart: unless-stopped
  logging: { driver: json-file, options: { max-size: "10m", max-file: "3" } }

services:
  vault-service:
    <<: *hard
    image: vault-service:local
    mem_limit: 4g
    memswap_limit: 4g # equal to mem_limit = no swap
    tmpfs: ["/tmp:size=64m,mode=1777,noexec,nosuid"]
    environment: # and the addresses, certificates and password files
      DOCVAULT_PUBLIC_ORIGIN: ${DOCVAULT_PUBLIC_ORIGIN:?delete .env and run init.sh}
      DOCVAULT_PACKS_ENABLED: ch-zh-tax
      DOCVAULT_CORPUS_SIGNING_KEY: /run/secrets/corpus_signing_key
    secrets:
      [
        corpus_signing_key,
        db_app,
        db_worker,
        oidc_accounts,
        oidc_web,
        s3_app,
        tls_ca,
        tls_vault_service_crt,
        tls_vault_service_key,
      ]
    networks: [app, identity, data, jobs]
    depends_on:
      migrate: { condition: service_completed_successfully }
      s3: { condition: service_healthy }
      keycloak: { condition: service_healthy }
    healthcheck:
      test: [CMD, sh, -c, "..."] # below

networks:
  edge: {}
  app: { internal: true }
  identity: { internal: true }
  data: { internal: true }
  jobs:
    name: docvault-jobs
    internal: true
    driver_opts: { com.docker.network.bridge.gateway_mode_ipv4: isolated } # part 04, 15.1
    labels: { docvault.role: jobs-network } # the runner uses only a labelled network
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

| Placeholder                                      | Value                                                                                                                             | From                                                                                                                           |
| ------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| `@PUBLIC_HOST_PORT@`                             | Address of the app without `https://`                                                                                             | `DOCVAULT_PUBLIC_HOST_PORT`                                                                                                    |
| `@BRAND_NAME@`                                   | Name of the app, max 60 letters, without `" \ < > & { } $ @` or a control character. The chart has the same rule for `brand.name` | `DOCVAULT_BRAND_NAME`, the same setting as for `vault-service`. If it is missing, the pages show "App", and the script says so |
| `@OIDC_WEB@`, `@OIDC_RUNNER@`, `@OIDC_ACCOUNTS@` | Secret of the client, 32 or more letters, digits, `-` or `_`                                                                      | The secret files `oidc_web`, `oidc_runner`, `oidc_accounts`                                                                    |

- The script is `deploy/ops/keycloak-realm.sh`. It writes `realm-docvault.json` with the mode 600 into the folder `DOCVAULT_REALM_DIR`. The filled file holds the three secrets, so only Keycloak gets it. A wrong value or an unknown placeholder stops the script, and no file is written.
- Keycloak loads the file at its start (`--import-realm`), but only when it has no realm `docvault`. A later change of the template does not reach a realm that exists.
- The password rule needs `deploy/keycloak/refused-passwords.txt` in the folder `data/password-blacklists` of Keycloak. Keycloak reads the list into a filter. The filter never misses a word of the list, but it also refuses a few passwords that are not in it. Measured in CI with this list and 20 million random passwords: about 1 of 1800. With the setting `false-positive-probability` at 10^-12 it was still about 1 of 22 000, so this setting is not the repair.

### 11.1 Clients

| Client              | Type                                        | Use                                                   | Settings                                                                                                                                                                                                                                          |
| ------------------- | ------------------------------------------- | ----------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `docvault-web`      | confidential, code flow, PKCE S256 required | Login of people                                       | Redirect URI exactly `https://<app host>/api/auth/callback`; return after logout exactly `https://<app host>/`; back-channel logout URL `https://<app host>/api/auth/backchannel-logout` with `sid` required; no password grant, no implicit flow |
| `docvault-runner`   | confidential, service account only          | `/internal`                                           | Role `sandbox-runner`, audience `docvault-internal`, token life 5 min                                                                                                                                                                             |
| `docvault-accounts` | confidential, service account only          | Delete a Keycloak user (architecture.md 4.13, step 4) | No role. One permission of the realm: `manage` for all users, only for tokens of this client                                                                                                                                                      |

- `docvault-runner` gets its role from a fixed entry of the client ("hardcoded role"), not from its user in Keycloak. So the template needs no user.
- The token of a client holds only the roles that its entry in the template names. No client can ask for an offline token: it would live longer than the login.
- Keycloak makes some clients itself in each realm. `account` is in the template without a login and without rights, so users have no account page: the operator resets a login. `admin-cli` has the password grant by default, so the realm refuses this grant for all clients.

**The right of `docvault-accounts`.** Measured with Keycloak 26.7.0 (`ci/accounts-right-cases.sh`):

- Each role of Keycloak was tried alone, as a fixed entry of a client. Only `manage-users` can delete a user; `realm-admin` can do it only because it holds this role too. `manage-users` also reads all users and can make a user an operator. So the client does not have it.
- The realm has `adminPermissionsEnabled`. The client `admin-permissions`, which Keycloak makes itself, holds the permission `manage` for the type `Users` and gives it only to `docvault-accounts`. Nobody gets a token of `admin-permissions`, because it has no secret. The template holds only its permissions.
- This client can delete, make and block a user, set a password, end the logins of a user, and end the wait after wrong passwords. It cannot list, count or read users, give a role, act as a user, or read the realm, its clients or its events.
- Keycloak cannot separate the deletion from a new password. A second permission that refuses `reset-password` also stops the deletion ([measurement](https://github.com/artyomsv/scrivener/actions/runs/51727443136), no test).
- After the deletion, Keycloak answers 403 for this ID, not 404, because the client must not learn which IDs exist. The role `query-users` would give 404, but as a fixed entry of the client it also lists all users (same measurement). So the service sends `POST /admin/realms/docvault/users` with the body `{}` after a 403 or 404. This test request makes no user. 403 means that the right is missing, so the task waits. 400 shows **only** that the right is there now. It does not show that the user is gone: the right can have come back after the first deletion was refused. So the service sends the deletion a second time, and that answer decides (next paragraph).

**How the service deletes a login.** Only the step `LOGIN` of an account deletion (part 02, section 14.2) does it, with the `sub` of its task. No request can name a user. The service takes a new token for each deletion, trusts only the CA of `docvault.login.ca`, and follows no redirect. Each question has a limit of 10 seconds (T). The paths for users are at the same server as `docvault.login.url`, below `/admin/realms/`. Only two answers mean "gone": 204, and 403 or 404 when the test request then gives 400 **and a second deletion gives 204, 403 or 404 again**. Without the second one, a right that somebody gives back between the two questions would make a login "gone" that is still there. Each other answer makes the task wait, with one of the codes below. There are cases where these answers come and the login is still there: see "Four cases stay open" after the table.

| Code               | Meaning                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `unreachable`      | No answer in time, a status of 500 or more, or an answer of more than 64 KB (T)                                                                                                                                                                                                                                                                                                                                                                                        |
| `tls`              | The certificate is not trusted, or it is for another host name                                                                                                                                                                                                                                                                                                                                                                                                         |
| `secret_not_valid` | The file of `docvault.accounts.secret-file` is gone since the start, or holds no good secret now (start check 21). Nothing was sent. Repair the file: the next try reads it again                                                                                                                                                                                                                                                                                      |
| `client_refused`   | The realm does not take the secret. So another realm at this address cannot say that a user is gone                                                                                                                                                                                                                                                                                                                                                                    |
| `right_missing`    | The client may not delete a user. Repair: the permission `manage` for all users of the realm, for `docvault-accounts`. A proxy that blocks all of `/admin` for the service gives the same answer: look at it first when the permission is there. A proxy that blocks only the method `DELETE` does **not** give this code: see the open cases below                                                                                                                    |
| `token_refused`    | The realm gave a token, but the paths for users answer 401. Two reasons are known. The client has no scope `kc-admin-api`: Keycloak wants it since 26.8.2, and a realm that exists does not get it by itself (artyomsv/scrivener#1311). Repair: give it the scope. Or Keycloak sees another public address for these paths than the one in the token: then the scope is no help. Repair: `docvault.login.url` and `KC_HOSTNAME` of Keycloak must name the same address |
| `user_id_refused`  | The `sub` has not the form of an ID of Keycloak. Nothing was sent                                                                                                                                                                                                                                                                                                                                                                                                      |
| `other`            | Any other answer                                                                                                                                                                                                                                                                                                                                                                                                                                                       |

Four cases stay open. In each one the service can say "gone" while a login is still there.

1. **Nothing between the service and Keycloak may block only the method `DELETE`.** Such a proxy or filter answers 403 to both deletions and lets the test request through, which gives 400. So the service would say "gone", and the login would stay. The service cannot see this today. An operator looks at the way to Keycloak before the first deletion of an account, and after each change of it. A better test request is planned before the step `LOGIN` is built (artyomsv/scrivener#315).
2. **No second permission for a user may exist in the realm.** One that refuses the deletion of a single user gives 403 for this user, and the test request still gives 400. So the service would say "gone", and the login would stay. The client cannot read permissions, so the service cannot see this. A test permits only the one permission in the template (T-ARC-19), and nobody looks at the realm of a stage that an operator has changed.
3. A new and empty Keycloak with the same realm and the same secret says "gone" for each user: this is true there, and the old login is only in the backup.
4. When two stages have the same secret and the address leads to the wrong one, the login in the right one stays. So each stage has its own secret.

A thief of the `docvault-accounts` secret who knows the ID of a user can delete this login, or take it over with a new password and an own second factor. This includes the login of an operator. He still cannot open a vault. This is written in the [risk list](../policies/README.md#risk-list).

### 11.2 Realm settings

| Setting                  | Value                                                                                                                                                                                                                                                                                                                                                                                                                      |
| ------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Self-registration        | off (FR-12)                                                                                                                                                                                                                                                                                                                                                                                                                |
| Second factor            | One-time code (TOTP) is a required action for each new user. The login flow requires it, also when somebody removed this action from a user. The first login sets it up. Later: login passkey, on the Keycloak host only                                                                                                                                                                                                   |
| Password rule            | min 12 characters, not the user name, not in `refused-passwords.txt` (T)                                                                                                                                                                                                                                                                                                                                                   |
| Brute-force protection   | on, 10 failures, then a wait that grows from 1 to 15 min (T)                                                                                                                                                                                                                                                                                                                                                               |
| Require TLS              | all requests                                                                                                                                                                                                                                                                                                                                                                                                               |
| Access token             | 5 min                                                                                                                                                                                                                                                                                                                                                                                                                      |
| Login session idle / max | 60 min / 10 h (T). The maximum must be equal to `docvault.session.login-max` (part 01). The vault has its own, shorter limits (L01, L02)                                                                                                                                                                                                                                                                                   |
| Refresh token            | used once, then replaced                                                                                                                                                                                                                                                                                                                                                                                                   |
| Scopes of `docvault-web` | Default: `acr`, `basic`, `profile`, `roles`. Optional: none. Both lists stand in the template, because Keycloak else takes those of the realm. The fresh login needs `acr` (part 01, section 12.2)                                                                                                                                                                                                                         |
| Realm roles              | `operator`, `corpus-editor`, `sandbox-runner`. No default role with rights: the default role of Keycloak holds no other role. The template also names `offline_access` and `uma_authorization`, because Keycloak gives them to each user when they are missing                                                                                                                                                             |
| Login event log          | kept 30 days (T). It holds user names and addresses, no vault data. It is only in the database: no login event goes to the log of the container. Two settings of section 16.4 keep the names of users out of this log                                                                                                                                                                                                      |
| Languages                | `de`, `en`. A language that the person has chosen at Keycloak comes first, then the one that the app names with `ui_locales` (part 01, section 12.1), then the browser, else `de`                                                                                                                                                                                                                                          |
| Open login               | Keycloak keeps one row for each open login in its database (`offline_user_session`, feature `persistent-user-sessions`, on by default): login name, network address, first and last use, browser, operating system and kind of device. The row goes with the logout or after the times above. Until then each dump takes it along (section 20.1). The privacy page names it, and `ci/test-keycloak-realm.sh` reads the row |
| Email                    | not used in the MVP. The token of `docvault-web` holds none, because the client has no scope `email`                                                                                                                                                                                                                                                                                                                       |

The admin console is not reachable from the internet: in Kubernetes only by port-forward, on local Docker on `127.0.0.1`. The first admin account of Keycloak is a client and no person. In other stages it is deleted after the set-up.

**The Keycloak database is as important as the vault database.** The `sub` is the only link between a person and the vault. If the realm is made new, each user gets another `sub`, and no login finds its vault. So both databases are backed up in the same run (section 20).

### 11.3 Look of the login pages

The login pages have the look, the words and the name of the app. Else a careful person takes them for a false website. The theme is the folder `deploy/keycloak/theme/docvault`. It is only for login pages, and only the realm `docvault` uses it (`loginTheme`). The admin console keeps the look of Keycloak.

| Part                 | Rule                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| -------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Base                 | The theme `keycloak.v2` of the image. All that we do not write comes from there, also each script                                                                                                                                                                                                                                                                                                                                                           |
| Colours, type, space | `tokens.css` is a copy of `design/brand/tokens.css`. The font and the mark are copies too. Light or dark follows the system                                                                                                                                                                                                                                                                                                                                 |
| Name                 | `displayName` of the realm, from `DOCVAULT_BRAND_NAME`. The title of the page, its head and the authenticator app of the user show it. The code name is on no page                                                                                                                                                                                                                                                                                          |
| Words                | `messages_de.properties` and `messages_en.properties` with the same keys. The three texts for a wrong password are equal, and the three for a wrong one-time code too. A locked login gets the same text as a wrong password, so the text does not tell it. Keycloak answers faster for a locked login; we cannot change this. The set-up of the second factor names apps for one-time codes and says: do not take the app that holds your password (FR-11) |
| Language             | The app names it (section 11.2). The theme hides the language switch of Keycloak                                                                                                                                                                                                                                                                                                                                                                            |
| Own page             | Only `login-config-totp.ftl`, the set-up of the second factor. It is written new, because the page of Keycloak gives its two fields no name for a screen reader                                                                                                                                                                                                                                                                                             |
| Changed copy         | Only `field.ftl`, with one other line. After the password, the page shows the user name in a field, and the label of Keycloak does not name this field                                                                                                                                                                                                                                                                                                      |
| Never                | A file from another address, an own script, a switch that turns off the escaping of a value, a header `<#ftl …>`, a change of the CSP of Keycloak                                                                                                                                                                                                                                                                                                           |

- T-ARC-45 checks each text file of the theme. Only a file that is equal to its original in the repository is free. `ci/test-keycloak-realm.sh` checks them in the real Keycloak: languages, name, files and CSP.
- **An update of Keycloak.** The same script has the SHA-256 hash of the page that ours replaces. A new hash is red. Then a person reads the change, takes it over into our page if it is needed, and writes the new hash. For `field.ftl` it takes our one change back and compares the whole file. The browser tests show the other pages.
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
- A name that is not in the list stops the start with `feature_unknown`. In a file, only the exact name counts: `docvault.features.a.b` is not the flag `a-b`. The environment writes `DOCVAULT_FEATURES_A_B`. So a spelling mistake, or an old flag, is seen at once.
- Some flags start something that nothing can end yet. The set `ONLY_IN_TESTS` of the same class names them, now only `account-deletion`: a deletion with a check runs, nobody can cancel it, and the steps that delete do not exist. No stage with real users may turn such a flag on. So a finished program with the flag on does not start (`feature_not_ready`), and only a test of Quarkus does. There the flag opens nothing else: the login, the check and the rights stay the same. The pull request with the last step takes the flag out of the set (artyomsv/scrivener#315), but not before P27 exists with its button "Cancel the deletion".

### 12.2 Secrets

| Secret                                                                                                                                                                                           | Used by                                                                                                                                                    | Change                                                            |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------- |
| Password `docvault_migrate`                                                                                                                                                                      | `migrate`. `db-init` sets it, as all passwords of roles. Never `vault-service`                                                                             | with each new host                                                |
| Password of the superuser of PostgreSQL                                                                                                                                                          | `postgres` at its first start, and `db-init`                                                                                                               | with each new host                                                |
| Password of the database role `keycloak`                                                                                                                                                         | Keycloak                                                                                                                                                   | yearly                                                            |
| Passwords `docvault_app`, `docvault_worker`                                                                                                                                                      | `vault-service`                                                                                                                                            | yearly, or at once after a leak                                   |
| Password `docvault_logclean`                                                                                                                                                                     | clean-up job                                                                                                                                               | yearly                                                            |
| Passwords `docvault_backup`, `keycloak_backup`                                                                                                                                                   | backup job                                                                                                                                                 | yearly                                                            |
| S3 key "app": read, write and list in the buckets `vault`, `corpus`, `control`. It cannot make, delete or change a bucket                                                                        | `vault-service`                                                                                                                                            | yearly                                                            |
| S3 key "admin": makes the buckets. Only in the local stack and with the bundled services of the chart                                                                                            | `db-init`                                                                                                                                                  | with each new host                                                |
| S3 key "backup_read": read and list in the buckets `vault`, `corpus`, `control`. It cannot write or delete there                                                                                 | backup job                                                                                                                                                 | yearly                                                            |
| S3 key "backup": read, write and list at the backup place and at the place of the copied delete list. It has no right on the live buckets. Two keys, because the backup place is another account | backup job                                                                                                                                                 | yearly                                                            |
| S3 key "backup_status": read and write `ops/backup-status.json` in the bucket `control`, and nothing else. An own key, so that the backup job can change no delete list and no object            | backup job                                                                                                                                                 | yearly                                                            |
| Client secrets `docvault-web`, `docvault-accounts`                                                                                                                                               | `vault-service`                                                                                                                                            | yearly                                                            |
| Client secret `docvault-runner`                                                                                                                                                                  | runner                                                                                                                                                     | yearly                                                            |
| Client secret `docvault-setup`, the first admin account of Keycloak                                                                                                                              | Keycloak at its first start, and `create-user.sh`                                                                                                          | deleted after the set-up; the local stack keeps it (section 11.2) |
| AI provider key                                                                                                                                                                                  | gateway of unit B. Kubernetes: Secret `ai-<providerId>` in the sandbox namespace, which the runner cannot read. Docker: the runner hands it over (part 04) | every 90 days (T)                                                 |
| Corpus signing key                                                                                                                                                                               | `vault-service`                                                                                                                                            | when needed; old public keys stay for checking                    |
| Private keys of certificates                                                                                                                                                                     | each service                                                                                                                                               | automatic                                                         |
| Public backup key (`age` recipient)                                                                                                                                                              | backup job                                                                                                                                                 | not secret                                                        |
| Private backup key                                                                                                                                                                               | **nobody on the server.** Two offline copies, owner only                                                                                                   | when needed; old key stays until old backups are gone             |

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

| No. | Check                                                                                                                                                                                                                                                                                               | Code                                                                              |
| --- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------- |
| 1   | `docvault.public-origin` is `https` and has only a host and a port                                                                                                                                                                                                                                  | `origin_not_valid`                                                                |
| 2   | The login cookie is forced to `Secure`; the list of trusted proxies is set and has no `/0` range                                                                                                                                                                                                    | `proxy_not_valid`                                                                 |
| 3   | `docvault_app` and `docvault_worker` own no table, are no superuser, have no BYPASSRLS, are no member of `docvault_migrate`                                                                                                                                                                         | `role_too_strong`                                                                 |
| 4   | Every table with access V or U (README 7) has row-level security ENABLED and FORCED                                                                                                                                                                                                                 | `rls_missing`                                                                     |
| 5   | The schema of the database is the one of this build, or a newer one on which this build still works                                                                                                                                                                                                 | `schema_mismatch`                                                                 |
| 6   | No other instance holds the instance lock (below)                                                                                                                                                                                                                                                   | `second_instance`. It does not stop the start: the service waits and is not ready |
| 7   | Real Java options: no debug port, agent, heap dump, flight recording                                                                                                                                                                                                                                | `java_option_refused`                                                             |
| 8   | `/tmp` is a memory file system; the root file system is not writable                                                                                                                                                                                                                                | `disk_writable`                                                                   |
| 9   | No swap for this process: cgroup swap limit is 0 or the host has none                                                                                                                                                                                                                               | `swap_active`                                                                     |
| 10  | No core dump: the limit is 1, or the core pattern of the host drops dumps. The limit 0 is enough only if the core pattern does not start with `\|`. No limit helps if it starts with `@`                                                                                                            | `core_dump_active`                                                                |
| 11  | Log level is not below INFO                                                                                                                                                                                                                                                                         | `log_level_refused`                                                               |
| 12  | The delete list is readable. All entries whose target still exists are planned again as deletion tasks, and these tasks are done. Exception: `UNLOCK_METHOD` waits for the next unlock (01, section 6.2)                                                                                            | `delete_list_unreadable`                                                          |
| 13  | Enabled packs are found, and their IDs and answer schemas are valid (below)                                                                                                                                                                                                                         | `pack_not_valid`                                                                  |
| 14  | Each name under `docvault.features` is in the list of flags (section 12.1)                                                                                                                                                                                                                          | `feature_unknown`                                                                 |
| 15  | The access log of Quarkus is off. It can write real paths into a file, past the log handler (section 16.3)                                                                                                                                                                                          | `access_log_refused`                                                              |
| 16  | The file of `docvault.corpus.signing-key` holds one key pair for P-256, and each file of `docvault.corpus.old-public-keys` holds one public key ([06, section 16.4](06-ai-analyst.md#164-signature))                                                                                                | `corpus_key_not_valid`                                                            |
| 17  | `docvault.storage.*` is complete: no value is missing (only `ca` may be), the address of S3 is `https`, the buckets `vault` and `control` have different names, the files of the CA and of the key are there and not empty                                                                          | `storage_config_not_valid`                                                        |
| 18  | `docvault.upload.unfinished` (L18) is at least two times the longest write to S3 (30 min, part 05, section 4)                                                                                                                                                                                       | `upload_limit_not_valid`                                                          |
| 19  | No flag is on that is only for tests (section 12.1)                                                                                                                                                                                                                                                 | `feature_not_ready`                                                               |
| 20  | `docvault.retention.deletion-wait` (L07) is missing or a time of at least 1 day. A shorter one, an empty value and a text that is no time are refused. A fresh login alone can plan a deletion, and the person needs time to cancel it                                                              | `deletion_wait_not_valid`                                                         |
| 21  | The file of `docvault.accounts.secret-file` holds the secret of the client `docvault-accounts` (section 11.1): 32 or more characters, no space. Else nobody sees the fault before the first deletion of an account waits for its end                                                                | `accounts_secret_not_valid`                                                       |
| 22  | `docvault.login.url` is `https` and is the address of a realm: it ends with `/realms/<name>`, without a slash after it. The host and the port (1 to 65535) are ones that the service can call, and no part of the path is `.` or `..`. The service sends the secrets of its clients to this address | `login_address_not_valid`                                                         |

The log line is `start_refused` with the code in `failureCode`. A command that is not `migrate`, `mark-storage` or `release-garbage` also gives it, with the code `command_unknown`. Two more codes come from the two pools (02, section 2):

| Code                        | Meaning                                                                                      |
| --------------------------- | -------------------------------------------------------------------------------------------- |
| `database_config_not_valid` | An address has a wrong form, or the file of a CA or a password is missing                    |
| `database_refused`          | No answer: address, certificate, password or server. `errorClass` has the class of the cause |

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
- Check 12 runs at **every** start, not only after a restore. So nobody can forget it. Most starts have nothing to do, because the targets are gone. Until it ends, the service is not ready. The actions per target type are in part 02, section 14.3.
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

| Namespace           | Content                                                                       | Pod Security level |
| ------------------- | ----------------------------------------------------------------------------- | ------------------ |
| `<release>`         | `web`, `vault-service`, `sandbox-runner`, clean-up and backup jobs            | `restricted`       |
| `<release>-data`    | PostgreSQL, SeaweedFS, Keycloak, `db-init`, only with `bundled.enabled: true` | `restricted`       |
| `<release>-sandbox` | Units, signature job                                                          | `restricted`       |

- `<release>` is the name of the Helm release. The chart makes the three namespaces, each with the policy `default-deny`, so they must not exist before. Helm keeps its own record in the namespace of `--namespace`, which must be another one.
- `helm uninstall` keeps the namespaces (`helm.sh/resource-policy: keep`), because one of them can hold the data.

The stages `test` and `owner` are two releases with own namespaces, databases, buckets and secrets (architecture.md 4.10).

### 14.2 Workloads

| Workload                   | Kind                                                          | Replicas                                       | Memory limit (T)               | Notes                                                                              |
| -------------------------- | ------------------------------------------------------------- | ---------------------------------------------- | ------------------------------ | ---------------------------------------------------------------------------------- |
| `web`                      | Deployment                                                    | 1; more is possible                            | 128 MiB                        | Config from the chart, certificate from cert-manager                               |
| `vault-service`            | Deployment, strategy `Recreate`                               | **always 1**; the chart refuses another number | 4 GiB, request = limit         | Init container `migrate`. `terminationGracePeriodSeconds: 60` for `IndexSave`      |
| `sandbox-runner`           | Deployment, `Recreate`                                        | 1                                              | 512 MiB                        | Only pod with an API token, until `vault-service` gets one at the gate step (14.5) |
| `postgres`, `s3`           | StatefulSet                                                   | 1                                              | 1 GiB each                     | Bundled only                                                                       |
| `keycloak`                 | StatefulSet                                                   | 1                                              | 1.5 GiB, as in the local stack | Bundled only. Normal start mode                                                    |
| `db-init`                  | Job, a new one for each `helm upgrade`                        | -                                              | 128 MiB                        | Bundled only. The script of section 10.1; it can run again                         |
| `backup`, `backup-request` | CronJobs: 01:30 UTC, and at minute 15 and 45 of each hour (T) | -                                              | 512 MiB each                   | `/ops/backup.sh`, and with the word `request`. Section 20                          |
| `log-clean`                | CronJob, 02:30 UTC                                            | -                                              | 128 MiB                        | `/ops/log-clean.sh` as the role `docvault_logclean`, L70 (section 10.1)            |
| `signature-update`         | CronJob, every 24 h                                           | -                                              | 4 GiB (T)                      | In the sandbox namespace                                                           |
| `access-log-copy`          | CronJob, daily                                                | -                                              | 256 MiB                        | From the gate step, bucket `audit` with object lock                                |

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
automountServiceAccountToken: false # true only for sandbox-runner; from the gate step also vault-service
enableServiceLinks: false
securityContext:
  runAsNonRoot: true
  runAsUser: <user of the image> # runAsGroup has the same number. The images of PostgreSQL and SeaweedFS name no user
  fsGroup: <the same number> # so the process can read its Secrets, which have the mode 0440
  seccompProfile: { type: RuntimeDefault }
containers:
  - image: <repository>@sha256:<digest> # a tag alone is refused
    securityContext:
      allowPrivilegeEscalation: false
      readOnlyRootFilesystem: true
      capabilities: { drop: [ALL] }
    volumeMounts: [{ name: tmp, mountPath: /tmp }]
volumes:
  - { name: tmp, emptyDir: { medium: Memory, sizeLimit: 64Mi } } # Keycloak: 128Mi
```

These are the settings of the common block in `deploy/local/compose.yml`. Two of them have no field in a pod: the core dump limit (section 13, check 10: the chart does not set it yet, E02-13, so until then the node must drop dumps) and the size of the container logs. Runbook R08 checks both on the node.

Probes of `vault-service` on port 9000 with HTTPS. `web` has only port 8443: its ready probe asks for the start page with the public host name, because `web` answers 421 to each other name, and its live probe opens the port. Each other path of port 9000 answers 404 (`ManagementPaths` in `vault-service`):

| Probe | Path                | Checks                                                                                                                        |
| ----- | ------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| start | `/q/health/started` | Start-up checks done; max 5 min (T)                                                                                           |
| ready | `/q/health/ready`   | PostgreSQL, S3, instance lock. **Not** Keycloak and not the AI provider: their failure must not stop reading of an open vault |
| live  | `/q/health/live`    | Process answers. Never the database or S3: their fault must not close all open vaults by a restart                            |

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

The chart also makes: the fixed service accounts `sandbox-work` and `sandbox-gateway` without rights, the fixed network policies of part 04, section 17.2, the resource quota with all keys set, and the Secret _name_ `ai-<providerId>`.

From the gate step, `vault-service` gets the right to create `tokenreviews`, and the chart installs the admission policies (content: part 04, section 18). The runner has no right on admission policies.

### 14.6 Chart rules, checked by `ci/test-chart.sh`

The script renders the chart with the production example and with the values of the test cluster. Each rule has a case and a planted fault that breaks it and must be found. `ci/chart-rule-cases.sh` names the case of each rule, and the script is red when one is missing.

| Rule | Text                                                                                                           | Not in the chart yet                                         |
| ---- | -------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------ |
| 1    | Every image has a digest. Ours are those of `release.json`                                                     |                                                              |
| 2    | Every pod has the settings of 14.3                                                                             |                                                              |
| 3    | Default-deny exists in each namespace                                                                          |                                                              |
| 4    | `vault-service` has one replica and `Recreate`                                                                 |                                                              |
| 5    | Only the runner has an API token, and from the gate step `vault-service` for `tokenreviews`                    | The runner. Until then no pod has a token                    |
| 6    | The role of the runner is exactly the list of part 04, 16.4                                                    | The runner. Until then no Role and no service account exists |
| 7    | The secret of `docvault_migrate` is only in the init container; the backup secrets only in the two backup jobs |                                                              |
| 8    | No secret value in the output: no Secret, no variable with a value from one, no password in an address         |                                                              |
| 9    | No port 8444 or 9000 in an Ingress, load balancer or NodePort                                                  |                                                              |
| 10   | No `hostPath`, `hostNetwork`, `hostPID`                                                                        |                                                              |
| 11   | A missing required value stops the render with a clear text                                                    |                                                              |
| 12   | `bundled.enabled` is false in the production example                                                           |                                                              |
| 13   | The sandbox namespace is not the release namespace                                                             |                                                              |
| 14   | The ingress passes TLS through. The chart itself makes no Ingress, no Gateway and no route                     |                                                              |
| 15   | Each object has a component label and the commit of the release                                                |                                                              |
| 16   | A new version alone changes no pod. `vault-service` reads it from a mounted folder                             |                                                              |
| 17   | With `registry`, each image comes from there and each pod has the pull secret                                  |                                                              |
| 18   | No object is a hook of Helm                                                                                    |                                                              |

### 14.7 Nodes

Runbook R08 checks each node: disks encrypted; swap off; core pattern drops dumps; clock in sync; `podPidsLimit` 512 or lower; Kubernetes 1.30 or newer; gVisor runtime class with its overlay set to `none` or `memory`; Kubernetes Secrets encrypted at rest; container logs rotated.

---

## 15. Network rules outside the sandbox

Default-deny for incoming and outgoing traffic in every namespace. Then only these paths. Rules inside a unit are in part 04.

| From                                             | To                                | Port                  | Note                                                 |
| ------------------------------------------------ | --------------------------------- | --------------------- | ---------------------------------------------------- |
| ingress or load balancer                         | `web`                             | 8443                  | Only public path of the app                          |
| ingress or load balancer                         | `keycloak`                        | 8444                  |                                                      |
| `web`                                            | `vault-service`                   | 8443                  |                                                      |
| `sandbox-runner`                                 | `vault-service`                   | 8444                  |                                                      |
| gateway pods (sandbox namespace)                 | `vault-service`                   | 8444                  |                                                      |
| `vault-service`                                  | `postgres` / `s3` / `keycloak`    | 5432 / S3 port / 8444 |                                                      |
| `keycloak`                                       | `postgres`                        | 5432                  |                                                      |
| `keycloak`                                       | `web`                             | 8443                  | Back-channel logout                                  |
| `db-init`                                        | `postgres`, `s3`                  | 5432, S3 port         | Bundled only                                         |
| `sandbox-runner`                                 | `keycloak`, Kubernetes API        | 8444, API port        |                                                      |
| `vault-service`                                  | Kubernetes API                    | API port              | Only from the gate step (TokenReview)                |
| `backup`                                         | `postgres`, `s3`, backup place    | 5432, S3 port, 443    |                                                      |
| `log-clean`, `access-log-copy`                   | `postgres`; the copy also `s3`    | 5432, S3 port         |                                                      |
| `signature-update`                               | internet without private ranges   | 443                   | What `freshclam` sends: section 14.4                 |
| gateway of unit B                                | AI provider                       | 443                   | Part 04                                              |
| Prometheus                                       | `vault-service`, `sandbox-runner` | 9000                  | Only with `metrics.enabled`                          |
| each pod in the column "From" inside the cluster | cluster DNS                       | 53                    | `postgres` and `s3` ask nobody, so they have no rule |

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

| Field                                                | Type                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | Example                                 |
| ---------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------- |
| `ts`                                                 | time, UTC                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | `1970-01-01T00:00:00Z`                  |
| `level`                                              | `INFO`, `WARN`, `ERROR`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |                                         |
| `service`, `version`                                 | fixed text                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | `vault-service`                         |
| `event`                                              | code from an enum                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | `job_ended`                             |
| `requestId`, `jobId`, `runnerId`                     | UUID                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |                                         |
| `installationId`, `markerId`                         | UUID of this installation, and the one in the marker of a bucket, only with the event `storage_marker_seen`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |                                         |
| `bucket`, `marker`, `markerBucket`, `otherFiles`     | role of a bucket, never its name, the state of its marker, the role in the marker, and the kind of a file of another bucket (02, section 12.4), only with the event `storage_marker_seen`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | `vault`, `ours`, `vault`, `delete_list` |
| `methodId`                                           | UUID of an unlock method, only with the events `method_content_damaged`, `old_key_missing` and `record_format_unknown`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |                                         |
| `periodId`                                           | UUID of a year, only with the events `period_content_damaged`, `old_key_missing` and `record_format_unknown`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |                                         |
| `recordType`                                         | Table of a locked record, only with the events `record_moved`, `record_format_unknown`, `record_content_damaged` and `old_key_missing`. `record_content_damaged` and, for an upload or a document, `old_key_missing`: a request could not open so many records (`count`) of this type (03, section 10). `record_moved`: somebody put the record below another row in the database (02, section 10.1). The line has only the type, and no alarm rule looks at it before artyomsv/scrivener#641. `record_format_unknown`: a newer build wrote it, or somebody changed it. Part 02, section 10 asks for an alarm. For now it is only this line: sections 19.1 and 19.2 have no rule for it yet, and artyomsv/scrivener#641 adds it. The line has the ID of a method or a year. For another kind it has no ID, because the log names no vault and no document | `period`                                |
| `route`                                              | template, never the real path                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             | `/api/documents/{documentId}`           |
| `method`, `status`, `durationMs`                     |                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |                                         |
| `jobType`, `jobState`, `attempt`, `failureCode`      | README 10. `failureCode` also holds the fixed codes of section 13, of `migrate` (02, section 15), of the release file (11, section 11.4), of the AI providers (06, section 3.4) and, with the events `deletion_run_failed`, `object_purge_failed`, `storage_away` and `storage_mark_failed`, the fault of S3 (05, section 4) or of `mark-storage` (02, section 12.4). With the events `object_garbage_stopped` and `object_garbage_release_failed` it holds the reason (02, section 12.3). With the event `security_alarm` it holds the kind of the alarm (section 19.2)                                                                                                                                                                                                                                                                                  |                                         |
| `commit`                                             | first 12 characters of the commit ID, only in `service_started` of an image                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               | `000000000000`                          |
| `logger`                                             | name of the logger, only with the event `library`. `other` if it does not have the form of a class name                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   | `io.quarkus`                            |
| `sqlState`, `constraint`                             | SQLSTATE and name of the constraint, only with the event `database_fault`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | `23505`                                 |
| `provider`                                           | ID of an AI provider in the configuration, only with the events `ai_provider_off` and `ai_provider_warned`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | `test-provider`                         |
| `packId`, `rule`                                     | ID of a pack; number of a rule for packs (README, section 16). Only with the event `pack_answer_refused`. No `rule` if the pack ended with an exception                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   | `test-pack`, `5`                        |
| `errorClass`, `errorAt`                              | class name; own class and line number                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     | Missing when an error has no cause      |
| `count`, `bytes`                                     | number                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |                                         |
| `files`, `withoutRow`, `due`, `otherKeys`, `leftOut` | numbers of objects in the bucket `vault` (02, section 12.3), only with the events `object_garbage_counted` and `object_garbage_stopped`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   | `1000`, `1`, `0`, `0`, `0`              |

Not in the log: `sub`, `LogUserId`, vault ID, document ID, address, query, body, cookie, header, file name, message of an exception, SQL, AI text. A request ID connects a user report with the log. A job ID, a method ID and a period ID are random and tell nothing without the database.

### 16.2 `SafeLog`

```java
public enum LogEvent { SERVICE_STARTED, START_REFUSED, START_WARNED, MIGRATE_ENDED, MIGRATE_FAILED, RELEASE_FILE_REFUSED, INSTANCE_LOCK_WAITS, INSTANCE_LOCK_TAKEN, INSTANCE_LOCK_LOST, REQUEST_ENDED, REQUEST_FAILED, JOB_CLAIMED, JOB_ENDED, INTAKE_ENDED, SECURITY_ALARM, DATABASE_FAULT, AI_PROVIDER_OFF, AI_PROVIDER_WARNED, PACK_ANSWER_REFUSED, IDEMPOTENCY_PURGE_FAILED, DELETION_RUN_FAILED, OBJECT_PURGE_ENDED, OBJECT_PURGE_FAILED, OBJECT_GIVE_UP_FAILED, OBJECT_GARBAGE_COUNTED, OBJECT_GARBAGE_STOPPED, OBJECT_GARBAGE_NOT_COUNTED, OBJECT_GARBAGE_DELETED, OBJECT_GARBAGE_FAILED, OBJECT_GARBAGE_RELEASED, OBJECT_GARBAGE_RELEASE_FAILED, STORAGE_AWAY, STORAGE_BACK, STORAGE_MARKER_SEEN, STORAGE_MARKED, STORAGE_MARK_FAILED, SESSION_END_FAILED, VAULT_CLOSE_FAILED, METHOD_CONTENT_DAMAGED, VAULT_CONTENT_DAMAGED, PERIOD_CONTENT_DAMAGED, RECORD_CONTENT_DAMAGED, DOCUMENT_MARKS_NOT_READ, RECORD_FORMAT_UNKNOWN, RECORD_MOVED, LIBRARY /* ... */ }

public final class SafeLog {
    public static void info(LogEvent event, Field... fields) { ... }
    public static void warn(LogEvent event, Field... fields) { ... }
    public static void warn(LogEvent event, Throwable cause, Field... fields) { ... }   // class names only
    public static void error(LogEvent event, Throwable cause, Field... fields) { ... }  // class names only
}

public sealed interface Field permits IdField, CodeField, NumberField, TimeField, CommitField, SqlField, ProviderField, PackField, RecordField { }
```

There is no method that takes a free text. `CodeField` takes only an enum and writes its `toString()`, so an enum of routes can give the template. `CommitField` takes only a full commit ID, `SqlField` only a SQLSTATE or the name of a constraint, `ProviderField` only a text with the form of a provider ID, `PackField` only one with the form of a pack ID, and `RecordField` only one with the form of a table name. `TimeField` is `durationMs`; `ts` comes from `SafeLog`. The name of a field is a constant of its type, so another name cannot be made. `agent` has a small copy (README 3.1, rule 6). `gateway`, `sandbox-runner` and `docproc` use the same fields and the same idea.

**`document_marks_not_read`** (WARN, only with `count`): a document or an upload was deleted, and so many other records of the vault did not open: documents, and uploads of copies. Such a document keeps its mark. A copy whose upload does not open can not take the place of the deleted paper, and its mark moves like the others (part 05, section 11.3). The line names no vault and no document. **The operator does nothing for the deletion.** The damage itself has its own line when a list reads these records (`record_content_damaged`). A record in an unknown format is different: the deletion itself also writes one `record_format_unknown` for each such record.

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

| Part                    | Setting                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| ----------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `web`                   | Section 9                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| PostgreSQL              | `log_statement=none`, `log_min_duration_statement=-1`, `log_parameter_max_length=0`, `log_parameter_max_length_on_error=0`, `log_min_error_statement=panic`, `log_error_verbosity=terse`, `log_min_messages=log`. The last one keeps errors of statements out of the log, because the message itself can hold a value: `invalid input syntax for type integer: "..."`. The service logs the SQLSTATE code instead. Start, stop, crash and refused logins stay in the log |
| JDBC driver             | `logServerErrorDetail=false`                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| Quarkus HTTP access log | off, and start check 15 refuses it. Our filter writes `REQUEST_ENDED` for each request to the public and to the internal port, also for a refused one. `route` is a constant of the list `Route`: the template, or `none`. A method outside the list is `OTHER`. The health port writes no line                                                                                                                                                                          |
| Keycloak                | WARN; login events in its database, 30 days (T). Two more settings, because Keycloak would write the name of a user into the log. `org.keycloak.services.resources.admin` is on ERROR: an operator typed a password that the rule refuses. The listener `jboss-logging` writes its events only on DEBUG: a failed login in the realm `master`                                                                                                                            |
| SeaweedFS               | object names are random; lowest level: `-stderrthreshold=ERROR`, only errors                                                                                                                                                                                                                                                                                                                                                                                             |
| Sandboxes               | no container log, or fixed codes only (part 04)                                                                                                                                                                                                                                                                                                                                                                                                                          |
| Traces                  | none in the MVP                                                                                                                                                                                                                                                                                                                                                                                                                                                          |

Technical logs are kept 14 days (T). They are not the access log (part 02), which has its own table and time (L70).

---

## 17. Metrics

Prometheus format on port 9000, path `/q/metrics`, extension `quarkus-micrometer-registry-prometheus` (name: check). Labels come only from fixed lists. Never a user, vault, document, file type or year.

| Metric                                                                | Type             | Labels                                                                                    |
| --------------------------------------------------------------------- | ---------------- | ----------------------------------------------------------------------------------------- |
| `http_server_requests_seconds`                                        | histogram        | `uri` (template), `method`, `status`                                                      |
| `docvault_open_vaults`                                                | gauge            | -                                                                                         |
| `docvault_index_bytes`                                                | gauge            | -                                                                                         |
| `docvault_unlock_total`                                               | counter          | `result`: `ok`, `failed`, `refused`, `capacity`                                           |
| `docvault_jobs`                                                       | gauge            | `type`, `state`                                                                           |
| `docvault_job_oldest_seconds`                                         | gauge            | `state`: `QUEUED`, `RESULT_STORED`. For `RESULT_STORED` only jobs whose vault is open now |
| `docvault_job_duration_seconds`                                       | histogram        | `type`, `result`                                                                          |
| `docvault_job_end_total`                                              | counter          | `type`, `code`                                                                            |
| `docvault_ocr_page_seconds`                                           | histogram        | -                                                                                         |
| `docvault_ai_tokens_total`, `docvault_ai_cost_micros_total`           | counter          | `provider`, `direction`                                                                   |
| `docvault_deletion_oldest_seconds`                                    | gauge            | -                                                                                         |
| `docvault_runner_last_seen_seconds`, `docvault_signature_age_seconds` | gauge            | -                                                                                         |
| `docvault_backup_age_seconds`                                         | gauge            | `kind`: `database`, `objects`, `restore_test`                                             |
| `docvault_security_alarm_total`                                       | counter          | `kind` of section 19.2                                                                    |
| `docvault_runner_units`, `docvault_runner_unit_start_seconds`         | gauge, histogram | `sandbox`: `a`, `b`                                                                       |

A request without a known route gets the label `uri="UNKNOWN"`. The canary test reads this endpoint too, because a wrong setting can put real paths into labels.

One user in the system means that "one failed unlock" points to this user. This is accepted: the operator already sees job states and cost per user ID (FR-91).

---

## 18. Operator data

Page P30 reads three paths (README 8.6, role `operator`). Part 03, section 14, fixes the bodies. The sources:

| Path                    | Fields                                                                                                                                                                     | Source                                                                                    |
| ----------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| `/api/admin/ops/jobs`   | Counts by type, state and failure code; list with job ID, type, state, attempt, tries, times, cost                                                                         | Worker role, readable columns of `vault.job`                                              |
| `/api/admin/ops/users`  | `sub`, cost and reserved cost of the month, padded size of stored objects                                                                                                  | Worker role on `vault.stored_object`, `vault.ai_month`, `vault.vault` (`id`, `owner_sub`) |
| `/api/admin/ops/system` | Version, open vaults, runners (last sign of life, version, signature time, units), index memory, last backup, last object copy, last restore test, oldest waiting deletion | `ops.runner_state`, memory, status file of the backup job                                 |

- **Backup age:** the backup job writes `ops/backup-status.json` into the bucket `control` after each good run: kind, end time, size, count of objects (form: section 20.2). `vault-service` reads it every 10 minutes (T).
- The class is `OpsReadDao` (part 02) with the worker role.
- No name, email, document count or type is shown. The email of a `sub` is in the Keycloak admin console.

---

## 19. Alarms

In the MVP only the owner uses the app. The operator page shows the state. Alarms with a message are required from the gate step (NFR-66), but the rules file exists earlier and is tested.

### 19.1 Rules (`deploy/alarms/docvault-rules.yaml`), all values (T)

| Alarm               | Condition                                                                                                                                                                                                                                                                              | Runbook |
| ------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------- |
| Service down        | No good answer of `/api/public-config` for 5 min, asked from **outside** the cluster                                                                                                                                                                                                   | R01     |
| Not ready           | `vault-service` not ready for 5 min                                                                                                                                                                                                                                                    | R01     |
| Backup old          | Database or object copy older than 26 h                                                                                                                                                                                                                                                | R02     |
| Daily backup failed | Entry `daily_run` of the status file older than 26 h. An extra dump does not count                                                                                                                                                                                                     | R02     |
| Restore test old    | Older than 100 days                                                                                                                                                                                                                                                                    | R03     |
| Queue stuck         | Oldest `QUEUED` job older than 15 min                                                                                                                                                                                                                                                  | R04     |
| Results wait        | Oldest `RESULT_STORED` older than 5 min while its vault is open                                                                                                                                                                                                                        | R04     |
| Runner lost         | No sign of life for 2 min                                                                                                                                                                                                                                                              | R04     |
| Signatures old      | Older than 3 days (warning), 6 days (error)                                                                                                                                                                                                                                            | R04     |
| Deletion late       | A deletion task that is not `DONE` or `CANCELLED`, and whose `due_at` is more than 24 h ago. Also a `PLANNED` one: a busy vault can hold it (02, section 14.1). Not an `UNLOCK_METHOD` in step `NEW`: after a restore it waits until the user changes the vault key (02, section 14.3) | R05     |
| Error rate          | More than 2% `internal_error` in 10 min                                                                                                                                                                                                                                                | R01     |
| Memory              | Index memory over 80% of L60                                                                                                                                                                                                                                                           | R01     |
| Certificate         | Ends in less than 14 days                                                                                                                                                                                                                                                              | R07     |
| Disk                | Less than 20% free on a data volume                                                                                                                                                                                                                                                    | R01     |
| Security            | `docvault_security_alarm_total` grows                                                                                                                                                                                                                                                  | R06     |

### 19.2 Security alarms

Made in `vault-service`. Counting per user happens in memory. The metric and the technical log get only the kind; the access log gets `SECURITY_ALARM` with the `LogUserId`. `vault_epoch_wrong` is only in the technical log.

| Kind                     | Condition                                                                                                                                     |
| ------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------- |
| `many_not_found`         | More than 30 answers `not_found` on ID paths for one user in 5 min                                                                            |
| `many_failed_unlocks`    | Limit L08 reached                                                                                                                             |
| `method_list_damaged`    | Check value of the method list is wrong                                                                                                       |
| `second_key_refused`     | A job token was used with a second public key                                                                                                 |
| `isolation_not_proven`   | A probe failed                                                                                                                                |
| `session_mismatch`       | Vault cookie with another `sub` or `sid`                                                                                                      |
| `session_row_damaged`    | The right cookie does not open `locked_vault_key` of its session row, and the epoch is not old (01, section 11.3)                             |
| `old_key_left`           | A row of `vault.old_vault_key` is there, and no key change needs it                                                                           |
| `old_row_unreadable`     | A data key has an epoch whose vault key is gone, so its record cannot be opened. Once for each unlock                                         |
| `vault_epoch_wrong`      | The vault in memory has another epoch than the database, and no key change runs                                                               |
| `corpus_signature_wrong` | A release or source version does not match its signature                                                                                      |
| `object_changed`         | A stored file does not open or has another size than its record says, or a page image does not match the hash in its page set (05, section 4) |
| `old_record`             | A record is older than its entry in the index (05, section 14.5)                                                                              |

An alarm message holds the kind, the time and a link to the operator page. No user ID. The channel (mail or a messenger) is an owner decision.

---

## 20. Backup

Targets: each day, lose max 24 hours, restore in max 8 hours (T), nothing older than 35 days (NFR-54, NFR-55, L72).

### 20.1 What is saved

| Data                           | How                                                                        | Not saved                                                                                              |
| ------------------------------ | -------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| Database `docvault`            | `pg_dump --format=custom --no-unlogged-table-data`, role `docvault_backup` | Rows of the schema `session`. The **table definitions** stay in the dump, or a restore would lack them |
| Database `keycloak`            | the same, role `keycloak_backup`                                           | -                                                                                                      |
| Bucket `vault`                 | Copy of new objects. Objects never change, a new version is a new object   | -                                                                                                      |
| Bucket `corpus`                | same                                                                       | -                                                                                                      |
| Bucket `control` (delete list) | Own copy to a **separate** place                                           | Never in the normal backup: a restore must not bring back an old list                                  |
| Configuration and secrets      | The owner keeps them outside the system, encrypted                         | -                                                                                                      |

Disk snapshots are not backups: they would copy the session table.

### 20.2 Steps of the job

1. Make both dumps. Pipe each through `age` (public key) straight to the backup place. No dump touches a disk. `/ops/backup.sh` of `ops-tools` does this with `/ops/dump-stream.sh`, one database after the other (details below).
2. **Then** copy new objects, and the delete list. This order matters: a row in the dump always finds its object. An object without a row is harmless.
3. Objects that are gone on the live side move to `removed/<date>/` at the backup place.
4. The job counts before it moves. If more than 20% (T) of all objects in the copy would move in one run, stop and raise the alarm. Then nothing moves. This stops a fault or an attacker from emptying the copy.
5. Read the new dumps back: size, `age` header, and the hash that was made while writing. The job cannot open them, because the private key is not there.
6. Delete dumps older than 34 days, `removed/` folders older than 33 days, and copied files of the delete list older than 40 days (L73). With one run per day no dump and no object is then older than 35 days. This step comes after step 5: a run without a good new dump deletes nothing.
7. Write `ops/backup-status.json`.

**Both dumps of step 1.** `backup.sh` makes one ID per run, the time in UTC, for example `19700101T000000Z`. The objects are `dumps/<run>/docvault.dump.age` and `dumps/<run>/keycloak.dump.age`, each with its `.sha256`. A run is good only if both hash files are there and fit.

- The first fault stops the job with exit code 1, and no later step runs. So the old status file stays. The codes are `docvault_failed` and `keycloak_failed`, after the code of the stream, `config_not_valid` with the name of the variable or file, and those of steps 2 to 7 below.
- All connections check the certificate and its name: PostgreSQL always with `sslmode=verify-full`, and the live storage and the backup place must have an `https` address. The variables `PGSSLMODE` and `RCLONE_NO_CHECK_CERTIFICATE` do not change this.
- Files in `/run/secrets`: `db_backup`, `db_keycloak_backup`, `s3_backup`, `s3_backup_read`, `s3_backup_status` and `backup_recipient` (the public key).
- Variables: `PGHOST` and `PGSSLROOTCERT`. For the live storage `DOCVAULT_S3_ENDPOINT`, `_PROVIDER` (a name of `rclone`), `_KEY_ID`, `_STATUS_KEY_ID`, `_BUCKET_VAULT`, `_BUCKET_CORPUS` and `_BUCKET_CONTROL`. For the backup place `DOCVAULT_BACKUP_S3_ENDPOINT`, `_PROVIDER`, `_KEY_ID`, `_BUCKET` and `_BUCKET_CONTROL`. `RCLONE_CA_CERT` only for an own CA.
- The log holds the ID of the run, the hashes, the codes, how many objects were in the copy and are gone, and how many files were deleted. It holds no name of an object. `ci/backup-cases.sh` tests all this with `TEST-` data.

**The objects of steps 2 to 4.** The same script does them after both dumps. `ci/backup-object-cases.sh` tests them.

| At the backup place                                                | Content                                                                   |
| ------------------------------------------------------------------ | ------------------------------------------------------------------------- |
| `current/vault/<key>`, `current/corpus/<key>`                      | The copy of the live objects. The keys are those of part 02, section 12.1 |
| `removed/<yyyy-mm-dd>/vault/<key>`, and the same for `corpus`      | Objects that were gone on this day (UTC)                                  |
| Other bucket `_BUCKET_CONTROL`: `deleted/<yyyy-mm-dd>/<uuid>.json` | The copy of the delete list. The job refuses the bucket of the dumps here |

- An object with a name that is in the copy is not copied again, because objects never change. So a damaged or replaced live object does not replace the good copy.
- From the bucket `control` only `deleted/` is copied. A file that is gone on the live side stays in the copy until step 6.
- The limit counts the objects in `current` before this run, both buckets together. The new objects and the delete list are copied before the job can stop at the limit, because the dumps of the run need them.
- Codes: `list_failed`, `copy_failed` with `vault`, `corpus` or `control`, `too_many_gone` and `move_failed`. A list that breaks stops the job. It never counts as an empty list.
- The lists of names are in `/tmp`, in memory. 16 MiB are enough for about 150,000 objects (calculated, not tested).
- With only a few objects, one deletion is more than 20%. Then each run ends with `too_many_gone` until a person has looked and moved the objects by hand. Whether the limit needs a smallest number is an open decision of the owner.

**Steps 5 to 7.** `backup-keep.sh` holds them, and `backup.sh` reads it. `ci/backup-keep-cases.sh` tests them with a moved time and plants each fault.

- **Two clocks.** The job looks at its own clock and at the time that the backup place gave to the last file of the new dumps. If they are more than one hour apart (T), or if the ID of the run is not from the last 24 hours, the run ends with `clock_wrong` before step 3. The age counts from the earlier clock.
- **Two witnesses for each file.** A file is old only if its name says so **and** the time that the storage gave it. So a new file with an old name, made while a clock was wrong, stays.

| Below                                      | Age by the name                   | Age by the storage                                                                                    |
| ------------------------------------------ | --------------------------------- | ----------------------------------------------------------------------------------------------------- |
| `dumps/`                                   | the run is 34 days old            | 34 days less one hour, because not each run needs the same time                                       |
| `removed/`                                 | the end of the day is 33 days old | 33 days                                                                                               |
| `deleted/` in the bucket `_BUCKET_CONTROL` | the end of the day is 40 days old | 40 days since the copy, and the entry is gone on the live side. Else the next run would copy it again |

- The job deletes only below these three folders. It makes all lists first. A name with another form, or from the future, ends the run with `name_not_known` and nothing is deleted: a person looks, because the job does not know how old the file is.
- After a run with a wrong clock, a person deletes the dumps that have a name from the future. Until then each daily run ends with `name_not_known`.
- The dumps of the run itself are never old: their ID is from the last 24 hours, and they were read back well just before. So a good dump is always left.
- Codes: `read_back_failed` with the name of the database, `clock_wrong`, `name_not_known`, `list_failed`, `delete_failed` and `status_failed`. After each of them the old status file stays, so the alarm "Backup old" comes.

The status file has one entry per line. `count` is the number of dumps or of objects in `current`. The restore test writes its own entry, and the job keeps it. Only the daily run writes `daily_run`. An extra dump keeps the old one, so it cannot hide that steps 3, 4 and 6 fail:

```json
[
  { "kind": "restore_test", "endedAt": "1970-01-01T00:00:00Z", "seconds": 1 },
  { "kind": "daily_run", "endedAt": "1970-01-01T00:00:00Z" },
  {
    "kind": "database",
    "endedAt": "1970-01-01T00:00:00Z",
    "bytes": 1,
    "count": 2
  },
  {
    "kind": "objects",
    "endedAt": "1970-01-01T00:00:00Z",
    "bytes": 1,
    "count": 1
  }
]
```

**The stream of step 1.** `dump-stream.sh` gets the public key and the target. It looks at the exit code of each part and ends with one fixed code: `dump_failed`, `encrypt_failed`, `upload_failed` or `hash_failed`. It hides the messages of the tools, because they name hosts and tables. It prints two hashes that were made while writing: of the dump, and of the stored object. **A dump that was cut is stored too:** when `pg_dump` dies, `age` and `rclone` see only the end of their input and finish well. So the script writes `<object>.sha256` last, with the hash of the object. A dump is good only if this file is there and its hash fits the object; nobody restores another one. Only the hash shows a cut dump that replaced a good one of the same name, because the old `.sha256` is then still there. `rclone` uploads parts of 5 MiB from memory, so one dump has max 48 GiB.

**Backup on request.** After each finished replacement of a vault code or recovery key, `vault-service` writes `ops/backup-request.json` into the bucket `control`. It holds only the time: `{"requestedAt":"1970-01-01T00:00:00Z"}`. A second CronJob looks every 30 minutes (T). If the request is newer than the last good database dump, it runs steps 1, 2, 5 and 7. The two jobs never run at the same time: whoever starts them must see to this, the script has no lock. The chart does it (section 14.2). The extra dump replaces the older extra dump of the same day. Reason: a restore of a backup from before the change refuses the old code or key, and if both were replaced, nothing opens the vault (section 21, step 10). A gap of about 30 minutes stays. So the restore uses the newest good dump first.

- The command is `backup.sh request`. Its run has `-extra` at the end of its ID, for example `dumps/19700101T000000Z-extra/`. The dump of the daily run is never replaced, and an extra dump replaces an older one only after it was read back well. Step 6 of the daily run deletes extra dumps by age too.
- The time of the request is compared with the **start** of the last good run, because its dump holds nothing that came later. The last good run is the newest one with all four files that is not later than the end time in the status file. So a dump that was not read back well does not count.
- Without a request the job writes `no request` and ends well. A request in another form ends it with `request_not_valid`.

Why `age` when the content is locked: the dump also holds readable technical data and the logins of Keycloak. `age` is a tool for this one job; it is not part of suite 1 and never sees vault keys. `ci/dump-stream-cases.sh` proves the stream with a test key.

### 20.3 Backup place

- Another account and another building than the live data. From the gate step: in Switzerland, with object lock.
- The key of the job may read, write and list. A move in step 3 is a copy and then a deletion in `current`, so the key also deletes there. It deletes nothing else, except by age in step 6 and an older extra dump. If the storage can limit a deletion, its settings say the same.
- For the status file the job has a third key, `backup_status` (section 12.2).
- The copied delete list has its own bucket, so that nobody restores it with the objects. Whether it also gets another account is part of the decision below.
- The place for the first production system of the owner is an open owner decision.

---

## 21. Restore

Runbook R03. Time target 8 hours (T). The restore test of CI follows the same script with `TEST-` data.

| Step | Action                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| ---- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1    | Stop `web`, `sandbox-runner`, `vault-service`, `keycloak`. Nobody can log in. Then find out if the live bucket `control` can still be read, because step 7 needs its delete list. If the old database still answers, write down its deletion tasks for step 9 (below)                                                                                                                                                                                                                                                                                                                        |
| 2    | Make an empty database server. Run `db-init` (roles are not in a dump)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| 3    | The owner opens the dumps with the offline backup key, on the restore machine, as a stream                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| 4    | `pg_restore` for `keycloak`, then for `docvault`, both from the **same** run                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 5    | Make **new** buckets for `vault` and `control`, and write their names into the settings. Copy objects back into the new `vault`, only those below `o/`: from `current/vault/`, plus those from `removed/<date>/vault/` that the restored rows name. The key in the new bucket begins with `o/` again. The old marker stays away                                                                                                                                                                                                                                                              |
| 6    | Run `psql -X -d docvault -v ai_cost=0.01 -f deploy/ops/after-restore.sql` with the real AI bill as the PostgreSQL superuser of the new server (below). `docvault_migrate` would see no row, because row-level security is forced. If the backup is from before `V15`, run `migrate` **before** this script (below): without the table `ops.installation` there is no ID. Then look at the names of the buckets and start `mark-storage`, first without `--real` (below)                                                                                                                      |
| 7    | Take the copied delete list from its separate place. If it cannot be found, stop: the owner decides, and all users are told. **Then add all files below `deleted/` of the live bucket `control`, if it still answers.** The copy is only as new as the last backup: without the live list, each record that was deleted after it comes back. A file has the same key in both places, so none is there twice. A copied entry stays. If the live file with the same key has another content, stop and look. After an attack, compare the two lists first (R06): a false entry deletes a record |
| 8    | Start `vault-service`. `migrate` brings the schema up. Check 12 of section 13 runs the command of part 02, section 14.3, and applies the delete list before the service is ready. Keycloak must run for the deletion of accounts, but its public path stays closed                                                                                                                                                                                                                                                                                                                           |
| 9    | Delete each record of the notes of step 1 again if the restored database has it, before anybody can log in. There is no tool for it yet ([UNVERIFIED](../UNVERIFIED.md)). Then run `deploy/ops/restore-check.sh`: counts, objects without row, rows without object, no session row, no deleted ID                                                                                                                                                                                                                                                                                            |
| 10   | Look for vaults in which every `ACTIVE` method is on the delete list: the user replaced the vault code **and** the recovery key after the backup. Nobody can open them (part 01, section 6.2). If there is one, stop: the owner decides, for example for a newer backup                                                                                                                                                                                                                                                                                                                      |
| 11   | Open the public paths. Write date and duration into the status file (`restore_test`)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |

**The notes of step 1.** Write down each `vault.deletion_task` whose entry can be missing in the delete list of step 7:

| Can the live delete list be read? | Which tasks                                                                                                                                         |
| --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| Yes                               | `RUNNING`, and the step is not `LISTED`. The others have their entry. For an `ACCOUNT` also `LISTED`, because it writes the entry only in this step |
| No                                | Each one in `RUNNING`, also in the step `LISTED`. And each one in `DONE` with a `finished_at` after the start of the last good backup               |

**A gap stays when the old database does not answer.** Nobody can see which records are in it. So tell the users the time from which it counts, and ask them to look at what they deleted since then:

- With the live list: about one minute before the fault. Also each record that was deleted while S3 or the bucket `control` was away (`deletion_run_failed` or `storage_away` in the log).
- Without the live list: all the time since the start of the last good backup, so up to 24 hours, or longer when a backup failed.

**The commands of step 6** (rules: 02, section 12.4). PostgreSQL and S3 must run, and `vault-service` must be off. In the local stack:

1. Only for a backup from before `V15`, and before `after-restore.sql`:

   ```bash
   docker compose -f deploy/local/compose.yml run --rm --no-deps migrate
   ```

2. Look. This writes nothing:

   ```bash
   docker compose -f deploy/local/compose.yml run --rm --no-deps vault-service mark-storage
   ```

3. Write the missing markers:

   ```bash
   docker compose -f deploy/local/compose.yml run --rm --no-deps vault-service mark-storage --real
   ```

4. Only as the table below says. The ID is the one in `markerId`:

   ```bash
   docker compose -f deploy/local/compose.yml run --rm --no-deps vault-service mark-storage --real --replace 00000000-0000-4000-8000-000000000000
   docker compose -f deploy/local/compose.yml run --rm --no-deps vault-service mark-storage --real --replace unreadable
   ```

In a cluster it is the same image with the settings and secrets of `vault-service` and `args: [mark-storage]`. The chart has no job for it yet; it comes with the restore script (artyomsv/scrivener#327).

Always look first. **Before `--real`, compare `count`:**

- `vault`: the number of objects that step 5 copied. Another number: stop and find the reason.
- `control`: 0 in a new bucket, because the delete list comes in step 7.

| What you see                                                              | What you do                                                                                                                                                                                                       |
| ------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `marker` is `ours` for both                                               | Nothing. The buckets are marked                                                                                                                                                                                   |
| `marker` is `missing`, and `count` is right                               | `--real`                                                                                                                                                                                                          |
| `marker` is `foreign`, and `markerBucket` is the same as `bucket`         | The bucket belongs to another installation, often the old live one. Better: take a new bucket. Else first read the warning below, then `--real --replace <markerId>`                                              |
| `marker` is `foreign`, and `markerBucket` is **not** the same as `bucket` | The two names changed places. Correct the names in the settings and look again. Never mark: the command refuses it                                                                                                |
| `marker` is `unreadable`                                                  | Find out whose bucket it is. Only when it is the right one: `--real --replace unreadable`                                                                                                                         |
| `otherFiles` is there, or the code is `other_files`                       | The bucket holds files that were written for another one. Mostly a name is wrong: correct it. If the name is right, a wrong copy brought the files: a person takes them away. Then look again. No word permits it |
| The two buckets need two different `--replace`                            | Take new buckets. Else delete one `installation.json` by hand, and look again                                                                                                                                     |
| The code is `unreachable`, `access_denied` or another fault of S3         | It is no answer about the marker. Repair the storage, the key or the name first                                                                                                                                   |

**Never use `--replace <markerId>` on the live bucket without a complete copy of it.** After it, the open deletion tasks of the restored database run in this bucket. Files that are newer than the backup have no row. The service does not delete them for 35 days after the new marker, and not before a person has started `release-garbage` (02, section 12.3). Start it only after the comparison of R05.

What `after-restore.sql` does, and why:

| Table                   | Change                                                                                                                                                                 | Reason                                                                                                                                                                           |
| ----------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `vault.idempotency_key` | Empty                                                                                                                                                                  | No old answers                                                                                                                                                                   |
| `vault.mail_outbox`     | Empty                                                                                                                                                                  | No old mail                                                                                                                                                                      |
| `vault.consent`         | End all consents                                                                                                                                                       | A consent that a user took back after the backup would be active again. Users must agree again                                                                                   |
| `vault.job_attempt`     | End each open attempt with `vault_locked`                                                                                                                              | Its job token must not work again. `LeaseSweep` charges its full reservation (part 04, section 5.2)                                                                              |
| `vault.job`             | `STARTING` and `RUNNING` go back to `WAITING_UNLOCK`, due now, without a lease. `tries` stays                                                                          | Their sandboxes are gone, and this is no fault of the job                                                                                                                        |
| `ops.installation`      | A new ID, once for each restored database. `marked_at` is set if it is empty. `garbage_stopped_at` is set, `garbage_permitted` is 0 and `garbage_without_row` is empty | The restored copy must not delete in the old live buckets (02, section 12.4), and files that are newer than the backup must not go before a person has looked (02, section 12.3) |
| `ops.unknown_object`    | Empty                                                                                                                                                                  | Its times belong to an older moment of the bucket. Each object without a row waits 7 days again                                                                                  |
| `vault.ai_month`        | Current month (UTC), each user: the highest of the restored value and the provider bill. A missing row is made                                                         | The limit must not start again at a lower number                                                                                                                                 |

All other tables stay as they are: `vault.app_user`, `vault.vault`, `vault.unlock_method`, `vault.old_vault_key`, `vault.key_change`, `vault.data_key`, `vault.stored_object`, `vault.upload`, `vault.page_set`, `vault.document`, `vault.value_set`, `vault.split_plan`, `vault.index_snapshot`, `vault.job_result`, `vault.agent_run`, `vault.proposal`, `vault.open_question`, `vault.period`, `vault.filing`, `vault.frozen_filing`, `vault.deletion_task`, `session.vault_session`, `session.unlock_check`, `corpus.source`, `corpus.source_version`, `corpus.corpus_release`, `corpus.corpus_event`, `audit.access_log`, `ops.runner_state`, `ops.flyway_schema_history`.

- Each table of README, section 7, is in the table above or in this list, and the script changes exactly the tables above. `AfterRestoreTest` compares the three. So a new table needs a decision here.
- `ai_cost` is the bill of the AI provider for this month in CHF. It is required: only digits, and a point before one or two decimals; 0 when there was no AI call. A person converts another currency and rounds up. With a missing or wrong value the script stops before the first change.
- The bill is one number for all users and names none of them. So it counts for each user. With more than one user, some reach their limit earlier in this month; nobody gets a higher one.
- The script is one transaction. A second run stops the deletion of files without a row again, starts their wait again (02, section 12.3), and changes nothing more. It leaves out a table that does not exist yet. It stops when another role than a superuser runs it, or in another database.

Limits that the owner must know:

- Work of the last hours is lost. The page after a restore says from which time the data is.
- A vault code or recovery key that was replaced after the backup is on the delete list, so the old one is refused. The new one is not in the backup and does not work either. The user unlocks with the other method; the key change runs again, and the app asks for a new code or key (NFR-54).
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

| Step of `release.yml`                                                               | By hand (dry run) | Tag                        |
| ----------------------------------------------------------------------------------- | ----------------- | -------------------------- |
| 1. The tag is on `master`, and all `gate` checks of this commit are green           | yes               | yes                        |
| 2. Changelog has a section for this version                                         | yes               | yes                        |
| 3. Build all images new, without cache                                              | yes               | yes                        |
| 4. Scan, SBOM, image rules                                                          | yes               | yes                        |
| 5. Stack test, browser test, restore test on exactly these images                   | yes               | yes                        |
| 6. Write `release.json`: image names, digests, versions of schema, formats and pack | shown             | release file               |
| 7. Push to the registry by digest                                                   | no                | yes, public packages (D16) |
| 8. Sign the digests and `release.json`                                              | no                | yes                        |
| 9. GitHub release with notes, SBOM, `release.json`. **No image file**               | no                | yes                        |

- **Local test:** a local stack may use images that were built on the same machine. Two builds of the same commit are not always equal, because system packages change; so digests of CI and of the machine can differ. A stage uses only released digests.
- **Signature:** `ssh-keygen -Y sign` with an own Ed25519 key (part 11, section 9.5). Nothing goes into a public list. The private key is in the GitHub environment `release`, which needs the approval of the owner.
- **A signature that nobody checks protects nothing.** `ci/release-verify.sh` runs before each deployment. From the gate step, the cluster refuses unsigned images with an admission tool; which tool: not verified.
- Architecture: `linux/amd64` only, until a target needs another one.
- Changelog: from the first deployed version. One small file per change in `changelog.d/`, joined at the release. It is also the change record for ISO control 8.32.

---

## 24. Runbooks and policies

`docs/runbooks/`, one page each. Public text: no host name, no address, no private process.

| No.          | Title                                                                                                                                    | When                |
| ------------ | ---------------------------------------------------------------------------------------------------------------------------------------- | ------------------- |
| R01          | Service down, slow or full                                                                                                               | Alarm               |
| R02          | Backup failed or old                                                                                                                     | Alarm               |
| R03          | Restore, and quarterly restore test                                                                                                      | Fault, each quarter |
| R04          | Jobs stuck, runner lost, signatures old                                                                                                  | Alarm               |
| R05          | Deletion late; account deletion without login                                                                                            | Alarm, request      |
| R06          | Leak of a secret, security alarm, data breach. Includes the report to the FDPIC (NFR-34) with a contact list kept outside the repository | Alarm, report       |
| R07          | Certificates and yearly change of secrets                                                                                                | Alarm, yearly       |
| R08          | New node or new cluster                                                                                                                  | Set-up              |
| R09          | New user, lost second factor                                                                                                             | Request             |
| R10          | Update and way back                                                                                                                      | Each release        |
| `release.md` | Make a release, repair in a hurry, new release key (part 11, section 10)                                                                 | Each release        |

R09 warns: a reset of the login never opens a vault, and an operator must not ask for a vault code or a recovery key.

`docs/policies/`, short pages for compliance.md 6.5: access, keys, development, suppliers, incidents, backup, deletion, risk list. Step 2a makes the folder with one page: which control is where, who owns it, what proves it.

---

## 25. Reuse from code-spire

Source: [code-spire](https://github.com/artyomsv/code-spire), commit `992eb3a`. Copied and adapted (TD7). `NOTICE` gets one line per copied file: source path, commit. Before the copy, the author history of the file is checked on a full clone.

| Take                                                                                               | From                                                                     | Change                                                            |
| -------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------ | ----------------------------------------------------------------- |
| Test tiers, Docker lock for tests                                                                  | root `build.gradle.kts`                                                  | Moved into a convention plugin; other modules                     |
| Forced versions with a reason                                                                      | same                                                                     | Date and age test added                                           |
| Workflow patterns: pinned actions, `changes` and `gate` jobs, kind clusters with and without rules | `.github/workflows/ci.yml`, `manifests.yml`                              | Fewer jobs, scripts in `ci/`                                      |
| Semgrep gate for new findings                                                                      | `semgrep.yml`                                                            | Script; report to the Security tab only while public              |
| CodeQL with a manual Java build, Gradle cache off                                                  | `codeql.yml`                                                             | Smaller                                                           |
| Image layers, package update argument                                                              | `Dockerfile`                                                             | One build stage, digests, read-only files                         |
| nginx: names found at request time, headers on one level, buffers for the login cookie             | `spire-ui/nginx/default.conf.template`                                   | No buffering, security headers, required host, TLS to the service |
| Compose habits: `:?`, health order, socket only in a profile                                       | `deploy/compose.yml`                                                     | TLS, secret files, internal networks                              |
| Sandbox namespace, quota, role of the runner                                                       | `deploy/helm/spire/templates/run-namespace.yaml`, `run-worker-rbac.yaml` | Fewer rights, admission policy                                    |
| Rule test with self-test                                                                           | `deploy/helm/spire/tests/render.sh`                                      | Rules of 14.6, here in `ci/test-chart.sh`                         |
| Realm template test                                                                                | `spire-arch`, `ProductionRealmTemplateIsSafeTest`                        | One template                                                      |
| Changelog tool, release with a dry run                                                             | `tools/changelog`, `release.yml`                                         | Later                                                             |

Not taken: kustomize and rendered manifests, multi-architecture builds, automatic merge of updates, the switch for a mode without login.

---

## 26. Not verified, and open

| Point                                                                                                                                                                                                                                                                          | How to close it                     |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ----------------------------------- |
| GitHub Actions, Dependabot, CodeQL and scanners with a SHA-256 repository                                                                                                                                                                                                      | Slice B01                           |
| `jlink` base image for Java 25                                                                                                                                                                                                                                                 | Slice B06                           |
| Browser with a local CA. Chromium in CI trusts it (`ci/test-browser-frame.sh`). Open: a password app on such a page ([record](../spikes/spike-1-vault-code.md))                                                                                                                | Spike 1, slice B08                  |
| SeaweedFS: TLS, versioning and object lock work (`ci/test-local-stack.sh`). Open: object lock at the final host of the storage                                                                                                                                                 | Before the gate                     |
| Quarkus: reload of certificates, metric labels for unknown paths                                                                                                                                                                                                               | Slices B09, B12                     |
| PostgreSQL gives up the instance lock of a dead computer after about 25 s, and the old instance stops before that (section 13). The settings are sent, but no test cuts the network                                                                                            | Two pods on two nodes, slice B14    |
| The steps for Windows from the first to the last: the build in WSL 2, and a browser with the local CA. The stack itself works on Docker Desktop, tried by hand on 25.12.2026                                                                                                   | Follow the steps by hand on Windows |
| Core dump limit 1 in a pod, and no dump on the host after the crash of a Java process (section 13)                                                                                                                                                                             | E02-13                              |
| The chart on k3s and with gVisor: the network rules, the start of all pods, the way in with TLS passed through. Kind with its own network is tested (`ci/test-cluster.sh`). Also open: `vault-service` trusts only the pods of `web-proxy`, a back-channel logout in a cluster | E36-10, E17-29, first stage         |
| Signature job with `freshclam` and `sigtool` (section 14.4). Loading and checking work in the trial with ClamAV 1.4.6, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51490953600)). Open: ClamAV 1.4.7, the answer 429 of the servers                   | Slice B17                           |
| `age` and `rclone` as a stream without a disk file: works (`ci/dump-stream-cases.sh`, `ci/backup-cases.sh`), also with the real tables of Keycloak (`BackupCopyTest`). Open: the real backup place, the copy of more than about 100 objects                                    | Slice B15                           |
| GitHub rules and prices for a private repository                                                                                                                                                                                                                               | Before the change                   |
| Admission tool for signed images; signature volume on several nodes; passing TLS through the ingress of the chosen host                                                                                                                                                        | Before D10                          |

---

## 27. Build slices

Each slice is one small pull request. "Needs" names slices of this part, or a part of the specification.

| No. | Slice                                                                                                                | Needs                           | Acceptance check                                                                                                                                            |
| --- | -------------------------------------------------------------------------------------------------------------------- | ------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------- |
| B01 | One empty workflow with checkout, gitleaks, Semgrep baseline and Dependabot in the SHA-256 repository                | -                               | Each tool runs or has a written second way; the result is in `docs/UNVERIFIED.md`                                                                           |
| B02 | Gradle skeleton: wrapper with hash, catalogue, `build-logic`, Spotless, Error Prone, one empty module `vault-crypto` | B01                             | A wrong format and a compiler warning each fail CI; a changed dependency hash fails                                                                         |
| B03 | `arch` module with file reader, tier test, top-level names, version test                                             | B02                             | Each rule has a self-test that finds a planted fault                                                                                                        |
| B04 | `ci.yml` with composite actions and `gate`                                                                           | B02                             | A failing fast test turns `gate` red; a skipped job does not leave it open                                                                                  |
| B05 | `security.yml`: secrets with own rules, file guard, dependencies, workflows, licences; local hook                    | B01                             | A planted `TEST-` file with an AHV-like number outside the exception fails; an exception past its date fails                                                |
| B06 | Java image build with bake file, start options, image rules, Trivy                                                   | B02                             | `vault-service` image with only a health path runs with a read-only root and without root rights; a debug option is refused                                 |
| B07 | `web` image: static page, headers, proxy to a test service                                                           | B06                             | Header test on `/`, a hashed file, 404 and `/api`; a 50 MB body creates no file in the container                                                            |
| B08 | Local stack: CA, secrets script, PostgreSQL, SeaweedFS, networks                                                     | B06, B07                        | `up` works on a clean machine; no port listens outside `127.0.0.1`; PostgreSQL refuses a connection without TLS                                             |
| B09 | `db-init`, `migrate`, start-up checks 1 to 11, instance lock                                                         | B08, part 02                    | A second instance waits; an owner role for the app stops the start                                                                                          |
| B10 | Keycloak with the realm template and its test                                                                        | B08                             | Login of `TEST-user-1` with a second factor through a small test client; no user or secret in the file. Slice K15 of part 01 proves the back-channel logout |
| B11 | `SafeLog`, log handler for libraries, PostgreSQL log settings                                                        | B09                             | A planted exception with `CANARY-` text in its message leaves no trace in any log                                                                           |
| B12 | Metrics and operator data                                                                                            | B11, part 03                    | Unknown paths give `UNKNOWN`; the three paths refuse a user without the role                                                                                |
| B13 | `images.yml` with stack test. Slice Q06 of part 10 adds the short browser path                                       | B07 to B10, part 01 (K06)       | A pull request that breaks the login turns `gate` red; no image is an artifact                                                                              |
| B14 | Chart: namespaces, default-deny, `web`, `vault-service`, bundled data services, `ci/test-chart.sh`                   | B09                             | Self-test finds each broken rule; install on kind is ready; a forbidden path is blocked, a permitted one answers                                            |
| B15 | Backup job with order, `age`, retention and status file                                                              | B08, B14                        | Backup of a `TEST-` stack; a dump holds no session row; a request makes one extra dump, and no request makes none; time moved by 35 days leaves no old file |
| B16 | Restore script, delete list at start, restore test in `nightly.yml`                                                  | B15, parts 02 and 05            | A document deleted after the backup is not there after the restore; a replaced method is refused and forces a key change; consents are ended                |
| B17 | Runner, sandbox namespace, role, signature job in the chart; `cluster.yml`                                           | B14, part 04 (slices 10 and 18) | `SCAN` job runs on kind; the runner refuses the cluster without network rules                                                                               |
| B18 | Alarm rules with a rule test; runbooks R01 to R10                                                                    | B12, B16                        | Each alarm fires in a test with sample numbers and names an existing runbook                                                                                |
| B19 | `release.yml` as a dry run; `release.json`; update and way back on kind                                              | B13, B14, B16                   | Update keeps a `DORMANT` session usable; no push happens                                                                                                    |
| B20 | Gate step: signing with check at deployment, admission policy, write-once log copy, alarm channel                    | B17 to B19, D10                 | An unsigned image and a changed command are refused; a log copy cannot be deleted before its time                                                           |
