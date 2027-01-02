#!/usr/bin/env bash
# Tests ci/changes.sh, ci/gate.sh, ci/gate-needs.sh, ci/review-list.sh, the limit of ci/planted-faults.sh, the
# guards of "build-without-docker" in ci/gradle-base-check.sh and the number of jobs in part 11, without GitHub.
# Needs bash, git and jq. First the scripts must pass all cases. Then each planted fault in a copy of the scripts must
# turn the named case red, so a case that tests nothing is found.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$name".
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
scripts=${SCRIPTS:-$(dirname "$self")}
# A copy of the scripts for a planted fault also holds this workflow.
workflow=$(dirname "$self")/../.github/workflows/ci.yml
[[ -z ${SCRIPTS:-} ]] || workflow=$SCRIPTS/ci.yml
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cases=0
red=0

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

# shellcheck source=ci/planted-faults.sh
. "$(dirname "$self")/planted-faults.sh"

# The names that are on, in the order of the table, or "exit <code>".
on() {
  local out code=0
  out=$("$scripts/changes.sh" "$@" 2>/dev/null) || code=$?
  if [[ $code -ne 0 ]]; then
    echo "exit $code"
  else
    sed -n 's/=true$//p' <<<"$out" | paste -sd ' ' -
  fi
}
files() { # event, path...
  local event=$1
  shift
  printf '%s\n' "$@" | on files "$event"
}
row() { # a row that is added to a copy of the table
  local copy=$work/table code=0
  rm -rf "$copy"
  mkdir "$copy"
  cp "$scripts/changes.sh" "$scripts/changes.paths" "$copy"
  echo "$1" >>"$copy/changes.paths"
  "$copy/changes.sh" all >/dev/null 2>&1 || code=$?
  echo "exit $code"
}
review() { # event, base, head. The names of the files, or the one sentence
  "$scripts/review-list.sh" "$@" | tail -n +3 | paste -sd ' ' -
}
based() { # name of the base, tested commit, head
  local code=0
  "$scripts/base-check.sh" "$@" >/dev/null 2>&1 || code=$?
  echo "exit $code"
}
gate() { # JSON
  local code=0
  "$scripts/gate.sh" <<<"$1" >/dev/null 2>&1 || code=$?
  echo "exit $code"
}

everything="java-fast java-build java-services dependency-files local-init ui docproc made-files images cluster chart-install self-tests-checks self-tests-runs self-tests-release build-rules keycloak-update open-vaults semgrep dependency-scan licence-check private-mode-check scan-tests"

test_paths() {
  same "each name is printed once" "$(wc -w <<<"$everything" | tr -d ' ')" \
    "$("$scripts/changes.sh" all 2>/dev/null | cut -d= -f1 | sort -u | wc -l | tr -d ' ')"
  same "all switches on everything" "$everything" "$(on all)"
  same "an unknown path switches on everything" "$everything" "$(files pull_request TEST-unknown/a.txt)"
  same "a known path does not hide an unknown one" "$everything" "$(files pull_request docs/a.md TEST-unknown)"
  same "a lock file in an unknown folder is unknown" "$everything" "$(files pull_request TEST-new/package-lock.json)"
  same "a folder with a longer name is unknown" "$everything" "$(files pull_request docs-TEST/a.md)"
  same "a Markdown file in an unknown folder is unknown" "$everything" "$(files pull_request TEST-new/a.md)"
  same "an empty list switches on everything" "$everything" "$(files pull_request "")"
  same "documents" "java-fast" "$(files pull_request docs/spec/TEST-a.md README.md)"
  same "the lists of codes and tables also test the UI and the database" "java-fast java-services ui" "$(files pull_request docs/spec/README.md)"
  same "the promises and the list of readable fields also test the UI and the database" "java-fast java-services ui" "$(files pull_request docs/architecture.md)"
  same "the decisions about a restore also test the database" "java-fast java-services" "$(files pull_request docs/spec/09-build-deploy-operate.md)"
  same "the texts of the user interface also test the UI" "java-fast ui images" "$(files pull_request docs/spec/08-user-interface.md)"
  same "the test values of the keys also test the UI" "java-fast java-build java-services ui docproc images semgrep" "$(files pull_request vault-crypto/src/test/vectors/suite-1.json)"
  same "the crypto of Java also tests docproc" "java-fast java-build java-services docproc images semgrep" "$(files pull_request vault-crypto/src/TEST.java)"
  same "the tokens of the brand also test the UI" "java-fast ui" "$(files pull_request design/brand/tokens.css)"
  same "the list of releases gives no work" "" "$(files pull_request releases.json)"
  same "a page of the design is a document" "java-fast" "$(files pull_request design/reference/TEST/a.html)"
  same "the list of the reference pictures also makes pictures" "java-fast ui images" "$(files pull_request design/reference/index.json)"
  same "a changelog fragment is a document" "java-fast" "$(files pull_request changelog.d/none-TEST.md)"
  same "a Java module" "java-fast java-build java-services images semgrep" "$(files pull_request vault-service/src/TEST.java)"
  same "a Markdown file inside a module is an image input" "java-fast java-build java-services images semgrep" "$(files pull_request agent/TEST.md)"
  same "the build file of a module" "java-fast java-build java-services dependency-files images semgrep" "$(files pull_request vault-service/build.gradle.kts)"
  same "a Java lock file" "java-fast java-build java-services dependency-files images semgrep dependency-scan licence-check" "$(files pull_request agent/gradle.lockfile)"
  same "the hashes of the Java libraries" "java-fast java-build java-services dependency-files docproc images build-rules semgrep dependency-scan licence-check" "$(files pull_request gradle/verification-metadata.xml)"
  same "the lock file of the plugins in the settings" "java-fast java-build java-services dependency-files images build-rules semgrep dependency-scan licence-check" "$(files pull_request settings-gradle.lockfile)"
  same "the job contract also tests docproc" "java-fast java-build java-services docproc images semgrep" "$(files pull_request job-contract/TEST.json)"
  same "a sandbox module needs the cluster" "java-fast java-build java-services images cluster semgrep" "$(files pull_request sandbox-k8s/TEST.java)"
  same "the UI" "java-fast ui images semgrep" "$(files pull_request ui/src/TEST.ts)"
  same "the browser tests" "java-fast ui images semgrep" "$(files pull_request e2e/tests/TEST.spec.ts)"
  same "the end of a vault after a test starts its proof" "java-fast ui images open-vaults semgrep" "$(files pull_request e2e/fixtures/vaultUser.ts)"
  same "the limit of open vaults starts the proof" "java-fast java-build java-services images open-vaults semgrep" \
    "$(files pull_request vault-service/src/main/java/docvault/service/session/OpenVaults.java)"
  same "the script of the browser set starts the proof" \
    "java-fast java-services dependency-files ui docproc images self-tests-checks open-vaults semgrep dependency-scan licence-check private-mode-check scan-tests" \
    "$(files pull_request ci/browser-set.sh)"
  same "a convention plugin starts the checks of the build" \
    "java-fast java-build java-services dependency-files docproc images build-rules semgrep" \
    "$(files pull_request build-logic/src/main/kotlin/TEST.kt)"
  same "the list of scanned files starts the checks of the build" "java-fast java-build java-services dependency-files images build-rules semgrep" \
    "$(files pull_request arch/build.gradle.kts)"
  same "the script of the checks of the build starts them" \
    "java-fast java-build java-services dependency-files ui docproc images build-rules semgrep dependency-scan licence-check private-mode-check scan-tests" \
    "$(files pull_request ci/gradle-base-check.sh)"
  same "a lock file adds two scans" "java-fast ui images semgrep dependency-scan licence-check" "$(files pull_request ui/package-lock.json)"
  same "the chart" "java-fast images cluster chart-install semgrep" "$(files pull_request deploy/helm/docvault/values.yaml)"
  same "a schema for the chart starts no cluster" "java-fast images cluster semgrep" "$(files pull_request deploy/helm/schemas/TEST.json)"
  same "the gateway needs the cluster and tests docproc" "java-fast java-build java-services docproc images cluster semgrep" "$(files pull_request gateway/src/TEST.java)"
  same "the list of foreign images" "java-fast java-services local-init ui images cluster chart-install self-tests-release keycloak-update semgrep scan-tests" "$(files pull_request deploy/images.lock)"
  same "a new tool for the cluster runs its tests again" \
    "java-fast java-build java-services dependency-files ui docproc made-files images cluster chart-install self-tests-checks self-tests-runs self-tests-release build-rules semgrep dependency-scan licence-check private-mode-check scan-tests" \
    "$(files pull_request ci/tools.lock)"
  same "the file of Calico runs the tests of the cluster" \
    "java-fast java-services dependency-files ui docproc images chart-install self-tests-checks semgrep dependency-scan licence-check private-mode-check scan-tests" \
    "$(files pull_request ci/calico.yaml)"
  same "a script with a self-test starts it" \
    "java-fast java-services dependency-files ui docproc images self-tests-runs semgrep dependency-scan licence-check private-mode-check scan-tests" \
    "$(files pull_request ci/watch.sh)"
  same "a tool with a self-test starts it" "java-fast images self-tests-release semgrep" "$(files pull_request tools/changelog/TEST.mjs)"
  same "the database roles" "java-fast java-services local-init images semgrep" "$(files pull_request deploy/postgres/TEST.sh)"
  same "the realm of Keycloak" "java-fast java-services local-init images keycloak-update semgrep" "$(files pull_request deploy/keycloak/TEST.json)"
  same "a migration of the database" "java-fast java-build java-services local-init images self-tests-release semgrep" \
    "$(files pull_request vault-service/src/main/resources/db/migration/TEST.sql)"
  same "the scripts of ops-tools" "java-fast local-init images semgrep" "$(files pull_request deploy/ops/TEST.sh)"
  same "the SQL after a restore" "java-fast java-services local-init images semgrep" "$(files pull_request deploy/ops/TEST.sql)"
  same "the images of the local stack" "java-fast local-init images semgrep" "$(files pull_request deploy/images/TEST.Dockerfile)"
  same "the first start of the local stack" "java-fast local-init ui images semgrep" "$(files pull_request deploy/local/init.sh)"
  same "a made file" "java-fast java-services docproc made-files images" "$(files pull_request testdata/made/TEST-a.pdf)"
  same "an official sample is no made file" "java-fast java-services docproc images" "$(files pull_request testdata/official/SOURCES.md)"
  same "the script of the made files" "java-fast made-files images semgrep" "$(files pull_request tools/test-files/make.py)"
  same "two paths are added together" "java-fast ui docproc images semgrep" "$(files pull_request ui/TEST.ts docproc/TEST.py)"
  same "the job filter tests everything" "$everything" "$(files pull_request ci/changes.paths)"
  same "the gate tests everything" "$everything" "$(files pull_request ci/gate.sh)"
  same "a push with an image input runs every scan" "java-fast ui images semgrep dependency-scan licence-check private-mode-check" "$(files push ui/src/TEST.ts)"
  same "a push with only documents runs no scan" "java-fast" "$(files push docs/TEST.md)"
  same "the rules of the secret scan start the tests of the scans" "java-fast images self-tests-release scan-tests" "$(files pull_request .gitleaks.toml)"
  same "a script in ci starts the tests of the scans" \
    "java-fast java-services dependency-files ui docproc images semgrep dependency-scan licence-check private-mode-check scan-tests" \
    "$(files pull_request ci/TEST.sh)"
  same "a schedule switches on everything" "$everything" "$(on schedule "" TEST)"
  same "a start by hand switches on everything" "$everything" "$(on workflow_dispatch "" TEST)"
  same "an unknown event is refused" "exit 2" "$(files TEST-event docs/a.md)"
  same "no arguments are refused" "exit 2" "$(on)"
  same "a complete row is accepted" "exit 0" "$(row "place TEST-new/ java-fast")"
  same "a row without names is refused" "exit 2" "$(row "place TEST-new/")"
  same "a row without a path is refused" "exit 2" "$(row "extra")"
  same "a list of names without a name is refused" "exit 2" "$(row "names")"
}

test_commits() {
  local zero=0000000000000000000000000000000000000000000000000000000000000000
  local start main branch moved checks
  export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
  export GIT_AUTHOR_NAME=TEST GIT_AUTHOR_EMAIL=TEST@invalid GIT_COMMITTER_NAME=TEST GIT_COMMITTER_EMAIL=TEST@invalid
  git init -q --object-format=sha256 "$work/repo"
  pushd "$work/repo" >/dev/null
  save() {
    mkdir -p "$(dirname "$1")"
    echo TEST >"$1"
    git add -A
    git commit -q -m TEST
    git rev-parse HEAD
  }
  start=$(save docs/a.md)
  branch=$(save "docs/ä b.md")
  git checkout -q --detach "$start"
  main=$(save ui/TEST.ts)

  same "a commit ID has 64 characters" 64 "${#start}"
  same "a push compares two commits" "java-fast ui images semgrep dependency-scan licence-check private-mode-check" "$(on push "$start" "$main")"
  same "a pull request ignores later work on master" "java-fast" "$(on pull_request "$main" "$branch")"
  same "a push with a zero ID switches on everything" "$everything" "$(on push "$zero" "$branch")"
  same "a missing base commit switches on everything" "$everything" "$(on push "${zero%?}1" "$branch")"
  same "a missing head commit is refused" "exit 2" "$(on push "$start" "${zero%?}1")"
  same "no change switches on everything" "$everything" "$(on push "$start" "$start")"

  mkdir -p docs
  git mv ui/TEST.ts docs/TEST.ts
  git commit -q -m TEST
  moved=$(git rev-parse HEAD)
  same "a moved file counts at its old place" "java-fast ui images semgrep" "$(on pull_request "$main" "$moved")"

  save ci/TEST.sh >/dev/null
  save ui/quarantine.yaml >/dev/null
  checks=$(save docs/b.md)
  same "review: files that decide about the checks" '- `ci/TEST.sh` - `ui/quarantine.yaml`' "$(review push "$moved" "$checks")"
  same "review: no such file" "None." "$(review pull_request "$start" "$branch")"
  same "review: no commit before" \
    "There is no commit to compare with. Read all of .github, ci, arch and quarantine.yaml." "$(review push "$zero" "$checks")"
  same "review: a run by the clock" "None. This run tests the whole commit and not a change." "$(review schedule "" "$checks")"
  same "review: a start by hand" "None. This run tests the whole commit and not a change." "$(review workflow_dispatch "" "$checks")"
  popd >/dev/null
}

# Pull request B has only documents. Its base is the branch of A, which has a file of the UI.
test_stacked() {
  local start lower upper repaired joined tested base
  base=$(sed -nE "s/^  BASE: .*&& '([^']+)' .*/\1/p" "$workflow")
  git init -q --object-format=sha256 "$work/stacked"
  pushd "$work/stacked" >/dev/null
  start=$(save docs/a.md)
  git update-ref refs/remotes/origin/master "$start"
  lower=$(save ui/TEST.ts)
  upper=$(save docs/b.md)
  same "stacked: the files of the lower branch are tested too" "java-fast ui images semgrep" "$(on pull_request "$base" "$upper")"
  # Git takes a tag before a branch of "origin".
  git tag origin/master "$lower"
  same "stacked: a tag with the name origin/master hides no file" "java-fast ui images semgrep" "$(on pull_request "$base" "$upper")"
  git tag -d origin/master >/dev/null
  same "stacked: ci.yml checks the base right before the filter" \
    "- name: A pull request on another branch holds the newest commit of that branch if: github.event_name == 'pull_request' env: BASE_NAME: \${{ github.event.pull_request.base.ref }} run: ci/base-check.sh \"\$BASE_NAME\" HEAD \"\$HEAD\" - name: Which jobs have work" \
    "$(awk '/^  changes:$/ { on = 1; next } /^  [^ ]/ { on = 0 } on' "$workflow" | grep -B 4 -A 1 'run: ci/base-check.sh' | sed 's/^ *//' | paste -sd ' ' -)"
  same "stacked: the branch holds its base" "exit 0" "$(based TEST-lower HEAD "$upper")"

  git checkout -q --detach "$lower"
  repaired=$(save ui/TEST-repair.ts)
  git merge -q --no-ff -m TEST "$upper"
  tested=$(git rev-parse HEAD)
  same "stacked: the base has a repair that the branch does not have" "exit 1" "$(based TEST-lower "$tested" "$upper")"
  same "stacked: the text says what to do" 1 \
    "$("$scripts/base-check.sh" TEST-lower "$tested" "$upper" 2>&1 | grep -c '^Merge the base branch into this branch and push\.')"
  same "stacked: an older commit of master is fine" "exit 0" "$(based master "$tested" "$upper")"
  git checkout -q --detach "$upper"
  git merge -q --no-ff -m TEST "$repaired"
  joined=$(git rev-parse HEAD)
  same "stacked: after the join it is fine" "exit 0" "$(based TEST-lower "$tested" "$joined")"
  same "stacked: a missing commit is no answer" "exit 2" "$(based TEST-lower TEST-commit "$upper")"
  same "stacked: no name of the base" "exit 2" "$(based "" "$tested" "$upper")"
  popd >/dev/null
}

test_gate() {
  local off='"changes":{"result":"success","outputs":{"ui":"false","docproc":"true"}}'
  same "gate: all jobs are green" "exit 0" "$(gate '{"TEST-a":{"result":"success","outputs":{}},"TEST-b":{"result":"success"}}')"
  same "gate: a red job" "exit 1" "$(gate "{$off,\"TEST-a\":{\"result\":\"failure\"}}")"
  same "gate: a cancelled job" "exit 1" "$(gate "{$off,\"TEST-a\":{\"result\":\"cancelled\"}}")"
  same "gate: a job that was switched off by name" "exit 0" "$(gate "{$off,\"ui\":{\"result\":\"skipped\"}}")"
  same "gate: a skipped job that has work" "exit 1" "$(gate "{$off,\"docproc\":{\"result\":\"skipped\"}}")"
  same "gate: a skipped job that changes does not name" "exit 1" "$(gate "{$off,\"static\":{\"result\":\"skipped\"}}")"
  same "gate: a skipped job without the job changes" "exit 1" "$(gate '{"ui":{"result":"skipped"}}')"
  same "gate: a switched-off job that ran and failed" "exit 1" "$(gate "{$off,\"ui\":{\"result\":\"failure\"}}")"
  same "gate: a red job changes, also with a job switched off" "exit 1" \
    "$(gate '{"changes":{"result":"failure","outputs":{"ui":"false"}},"ui":{"result":"skipped"}}')"
  same "gate: a red job does not hide behind a green one" "exit 1" "$(gate '{"TEST-a":{"result":"failure"},"TEST-b":{"result":"success"}}')"
  same "gate: a job without a result" "exit 1" "$(gate '{"TEST-a":{}}')"
  same "gate: an unknown result" "exit 1" "$(gate '{"TEST-a":{"result":"TEST-new"}}')"
  same "gate: all steps are green or switched off" "exit 0" \
    "$(gate '{"changes":{"outcome":"success","outputs":{"TEST-b":"false"}},"TEST-a":{"outcome":"success"},"TEST-b":{"outcome":"skipped"}}')"
  same "gate: a skipped step that has work" "exit 1" \
    "$(gate '{"changes":{"outcome":"success","outputs":{"TEST-b":"true"}},"TEST-b":{"outcome":"skipped"}}')"
  same "gate: a red step that may continue" "exit 1" "$(gate '{"TEST-a":{"outcome":"failure","conclusion":"success"}}')"
  same "gate: two red steps are both named" "RED  TEST-a: failure RED  TEST-c: failure" \
    "$("$scripts/gate.sh" <<<'{"TEST-a":{"outcome":"failure"},"TEST-b":{"outcome":"success"},"TEST-c":{"outcome":"failure"}}' | grep '^RED' | paste -sd ' ' -)"
  same "gate: no jobs" "exit 2" "$(gate '{}')"
  same "gate: empty input" "exit 2" "$(gate '')"
  same "gate: broken input" "exit 2" "$(gate '{"TEST-a":')"
}

needs() { # the lines of the jobs
  printf 'on:\n  push:\njobs:\n%s\n' "$1" >"$work/workflow.yml"
  needs_of "$work/workflow.yml"
}
needs_of() { # workflow file
  local code=0
  "$scripts/gate-needs.sh" "$1" >/dev/null 2>&1 || code=$?
  echo "exit $code"
}

test_gate_needs() {
  local jobs=$'  TEST-a:\n    needs: TEST-b\n    steps:\n      - run: TEST\n  TEST-b:\n    steps: []\n  gate:\n    name: TEST'
  same "needs: every job is in the list" "exit 0" "$(needs "$jobs"$'\n    needs:\n      - TEST-a\n      - TEST-b # TEST\n    if: always()')"
  same "needs: a list in one line" "exit 0" "$(needs "$jobs"$'\n    needs: [TEST-a, TEST-b]\n    steps: []')"
  same "needs: a job is not in the list" "exit 1" "$(needs "$jobs"$'\n    needs:\n      - TEST-a\n    if: always()')"
  same "needs: a job is only in a comment of the list" "exit 1" "$(needs "$jobs"$'\n    needs:\n      - TEST-a\n      # - TEST-b\n    if: always()')"
  same "needs: a job after the gate is not in the list" "exit 1" "$(needs "$jobs"$'\n    needs: [TEST-a, TEST-b]\n  TEST-d:\n    steps: []')"
  same "needs: a comment is not a job" "exit 0" "$(needs $'  # TEST-c:\n'"$jobs"$'\n    needs: [TEST-a, TEST-b]')"
  same "needs: a gate without a list" "exit 2" "$(needs "$jobs")"
  same "needs: no jobs" "exit 2" "$(needs "")"

  jobs=$'  changes:\n    outputs:\n      TEST-a: TEST # TEST\n    steps: []\n  gate:\n    needs: [changes, TEST-a]\n  TEST-a:\n'
  same "needs: a job reads its output of changes" "exit 0" "$(needs "$jobs"$'    if: needs.changes.outputs.TEST-a == true')"
  same "needs: no job reads an output of changes" "exit 1" "$(needs "$jobs"$'    # if: needs.changes.outputs.TEST-a == true')"
  same "needs: a job reads an output that changes does not have" "exit 1" \
    "$(needs "$jobs"$'    if: needs.changes.outputs.TEST-a == true && needs.changes.outputs.TEST-b == true')"
}

# The real job java-build cannot go without a red check.
test_java_build() {
  local copy=$work/java-build.yml result
  local changes='"changes":{"result":"success","outputs":{"java-build":"true","build-rules":"true"}}'
  same "java-build: ci.yml is complete" "exit 0" "$(needs_of "$workflow")"
  sed '/^      - java-build$/d' "$workflow" >"$copy"
  same "java-build: it is not in the list of the gate" "exit 1" "$(needs_of "$copy")"
  awk '/^  [^ ]/ { off = ($1 == "java-build:") } !off' "$workflow" >"$copy"
  same "java-build: the job is lost" "exit 1" "$(needs_of "$copy")"
  sed -i '/^      - java-build$/d' "$copy"
  same "java-build: the job and its place in the list are lost" "exit 1" "$(needs_of "$copy")"
  for result in cancelled failure skipped; do
    same "java-build: it has work and is $result" "exit 1" "$(gate "{$changes,\"java-build\":{\"result\":\"$result\"}}")"
  done
  same "java-build: the paths switched it off" "exit 0" \
    "$(gate "{${changes//true/false},\"java-build\":{\"result\":\"skipped\"}}")"
}

# The guards around the only run of the fast tests. Small programs stand for Gradle and Docker.
without_docker() { # the last line of Gradle, when Docker answers: never, before or after
  local copy
  copy=$(mktemp -d "$work/docker.XXXXXX")
  mkdir "$copy/ci" "$copy/bin"
  cp "$scripts/gradle-base-check.sh" "$copy/ci"
  printf '#!/usr/bin/env bash\n[[ -e "%s/answers" ]]\n' "$copy" >"$copy/bin/docker"
  {
    printf '#!/usr/bin/env bash\necho "%s"\n' "$1"
    [[ $2 != after ]] || printf 'touch "%s/answers"\n' "$copy"
  } >"$copy/gradlew"
  chmod +x "$copy/bin/docker" "$copy/gradlew"
  [[ $2 != before ]] || touch "$copy/answers"
  PATH=$copy/bin:$PATH "$copy/ci/gradle-base-check.sh" build-without-docker 2>&1 | grep -E '^(OK|FAIL): ' || true
}

test_without_docker() {
  local ran='> Task :vault-crypto:testFast'
  same "without Docker: all fast tests ran" "OK: all modules build, and testFast runs without Docker" \
    "$(without_docker "$ran" never)"
  same "without Docker: no fast test ran" "FAIL: no fast test ran" "$(without_docker TEST never)"
  same "without Docker: a result is an old one" "FAIL: a fast test did not run" \
    "$(without_docker "$ran"$'\n> Task :text-index:testFast UP-TO-DATE' never)"
  same "without Docker: an old result of a module with a digit" "FAIL: a fast test did not run" \
    "$(without_docker "$ran"$'\n> Task :sandbox-k8s:testFast FROM-CACHE' never)"
  same "without Docker: it still answers" "FAIL: Docker still answers" "$(without_docker "$ran" before)"
  same "without Docker: it answers again after the tests" "FAIL: Docker answers again, so a fast test could use it" \
    "$(without_docker "$ran" after)"
}

# The machines that a workflow starts. A job that the job "changes" switches off has none, and a job with
# parts has one for each. It reads the layout that Prettier writes.
machines() { # workflow file, the names that are on
  awk -v on=" $2 " '
    function add() { if (job != "" && runs) total += parts ? parts : 1 }
    /^[^ #]/ { in_jobs = ($1 == "jobs:"); next }
    !in_jobs { next }
    /^  [^ #]/ { add(); job = $1; runs = 1; parts = 0; in_matrix = 0; next }
    job == "changes:" && /^      [a-z-]+: .*steps\.filter\.outputs\./ {
      name = $3
      sub(/.*outputs\./, "", name)
      source[substr($1, 1, length($1) - 1)] = name
    }
    /^    if: needs\.changes\.outputs\./ {
      name = $2
      sub(/.*outputs\./, "", name)
      runs = (name in source) && index(on, " " source[name] " ") > 0
    }
    /^      matrix:/ { in_matrix = 1; next }
    /^    [^ #]/ || /^      [^ #]/ { in_matrix = 0 }
    in_matrix && /^          - part: / { parts++ }
    in_matrix && /^        part: \[/ { parts = split($0, list, ",") }
    END { add(); print total + 0 }
  ' "$1"
}

# All jobs of the account share one limit, so part 11 says how many a pull request starts.
test_job_numbers() {
  local root ci images on_names
  root=$(dirname "$self")/..
  on_names=$(files pull_request vault-service/src/TEST.java ui/src/TEST.ts docproc/TEST.py)
  ci=$(machines "$workflow" "$on_names")
  images=$(machines "$root/.github/workflows/images.yml" "$on_names")
  same "numbers: the jobs of a pull request and of a merge are the ones in part 11" \
    "A normal pull request starts at most $((ci + images + 2)) jobs: $ci in \`ci.yml\`, $images in \`images.yml\`, \`security gate\` and \`cluster gate\`. A merge starts at most $((ci + 1 + images)): $ci, 1, and $images in \`images.yml\`." \
    "$(grep -o '^A normal pull request starts at most .* A merge starts at most [^.]*`images\.yml`\.' "$root/docs/spec/11-ci-cd-and-release.md")"
  same "numbers: two pull requests at the same time are the ones in part 11" "with $((2 * (ci + images + 2))) jobs" \
    "$(grep -o 'So two pull requests at the same time, with [0-9]* jobs' "$root/docs/spec/11-ci-cd-and-release.md" | sed 's/.*, //')"
  same "numbers: a change of only documents starts fewer jobs" yes \
    "$([[ $(machines "$workflow" "$(files pull_request docs/TEST.md)") -lt $ci ]] && echo yes)"
}

# Each machine of the job browser-repeat must get its own part. With 3/3 on all three machines a test runs
# only 9 times, and every machine is green.
own_parts() { # workflow file
  local line
  while IFS= read -r line; do
    [[ $(tr -d '\r' <"$1" | sed 's/^ *//' | grep -cF -- "$line") -eq 1 ]] || {
      echo wrong
      return
    }
  done <<'LINES'
part: ${{ fromJSON(needs.changes.outputs.parts) }}
PART: ${{ matrix.part }}/${{ strategy.job-total }}
ci/repeat-browser-tests.sh --part "$PART"
LINES
  echo right
}

test_own_parts() {
  local workflow fault
  workflow=$(dirname "$self")/../.github/workflows/images.yml
  same "repeat: each machine gets its own part" right "$(own_parts "$workflow")"
  for fault in 's|PART: .*|PART: 3/3|' 's|{ matrix.part }|{ strategy.job-total }|' 's| --part "$PART"||' 's|part: .*fromJSON.*|part: [1, 2]|'; do
    sed "$fault" "$workflow" >"$work/images.yml"
    same "repeat: planted fault $fault" wrong "$(own_parts "$work/images.yml")"
  done
}

most_at_once() { # The most faults that ran at the same time on a machine with 2 cores
  (
    work=$(mktemp -d "$work/limit.XXXXXX")
    # shellcheck source=ci/planted-faults.sh
    . "$scripts/planted-faults.sh"
    # A test may have a function with this name. It must not switch off the limit.
    jobs() { :; }
    nproc() { echo 2; }
    same() { :; }
    # shellcheck disable=SC2329 # fault_later calls it.
    one() {
      echo 1 >>"$work/log"
      sleep 0.5
      echo -1 >>"$work/log"
    }
    for _ in 1 2 3 4 5; do fault_later TEST one; done
    fault_results
    awk '{ now += $1; if (now > most) most = now } END { print most }' "$work/log"
  )
}

test_fault_limit() {
  same "faults: as many at the same time as cores, never more" 2 "$(most_at_once)"
}

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, script, sed command

find_fault() { # as for "plant"
  local copy out code=0
  copy=$(mktemp -d "$work/copy.XXXXXX")
  cp "$scripts/changes.sh" "$scripts/changes.paths" "$scripts/gate.sh" "$scripts/gate-needs.sh" \
    "$scripts/review-list.sh" "$scripts/base-check.sh" "$scripts/planted-faults.sh" \
    "$scripts/gradle-base-check.sh" "$workflow" "$copy"
  sed "$3" "$copy/$2" >"$copy/new"
  if cmp -s "$copy/new" "$copy/$2"; then
    echo "the sed command changed nothing in $2"
    return
  fi
  cat "$copy/new" >"$copy/$2" # keeps the file mode
  out=$(SCRIPTS=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

test_paths
test_commits
test_stacked
test_gate
test_gate_needs
test_java_build
test_without_docker
test_job_numbers
test_own_parts
test_fault_limit
if [[ -z ${SCRIPTS:-} ]]; then
  plant "an unknown path switches on everything" changes.sh 's/everything "unknown path.*/true/'
  plant "a Java module" changes.paths '/^place vault-service/s/ java-build//'
  plant "a convention plugin starts the checks of the build" changes.paths '/^place build-logic/s/ build-rules//'
  plant "the list of scanned files starts the checks of the build" changes.paths '/^place arch/s/ build-rules//'
  plant "the script of the checks of the build starts them" changes.paths '/^extra ci.gradle-base-check.sh/d'
  plant "needs: no job reads an output of changes" gate-needs.sh 's/if (!(name in read))/if (0)/'
  plant "needs: a job reads an output that changes does not have" gate-needs.sh 's/if (!(name in has))/if (0)/'
  plant "java-build: the job and its place in the list are lost" gate-needs.sh 's/if (!(name in read))/if (0)/'
  plant "java-build: ci.yml is complete" ci.yml '/^      - java-build$/d'
  plant "java-build: it is not in the list of the gate" gate-needs.sh 's/^  exit 1$/  exit 0/'
  plant "without Docker: no fast test ran" gradle-base-check.sh 's/ || fail "no fast test ran"/ || true/'
  plant "without Docker: a result is an old one" gradle-base-check.sh '/fail "a fast test did not run"/d'
  plant "without Docker: an old result of a module with a digit" gradle-base-check.sh 's/:\[^:\]+:testFast/:[a-z-]+:testFast/'
  plant "without Docker: it still answers" gradle-base-check.sh '/fail "Docker still answers"/d'
  plant "without Docker: it answers again after the tests" gradle-base-check.sh '/fail "Docker answers again/d'
  plant "numbers: the jobs of a pull request and of a merge are the ones in part 11" ci.yml 's/^          - part: 3$/&\n          - part: 4/'
  plant "numbers: two pull requests at the same time are the ones in part 11" ci.yml 's/^          - part: 3$/&\n          - part: 4/'
  plant "a lock file in an unknown folder is unknown" changes.sh 's/\[\[ .* == extra \]\] || known=yes/known=yes/'
  plant "a push with a zero ID switches on everything" changes.sh 's/everything "there is no commit before"/true/;s/everything "the list of files is empty"/true/'
  plant "a moved file counts at its old place" changes.sh 's/ --no-renames//'
  plant "a pull request ignores later work on master" changes.sh 's/\$base\.\.\.\$head/$base..$head/'
  plant "a schedule switches on everything" changes.sh 's/everything "a run by the clock"/fail TEST/'
  plant "a start by hand switches on everything" changes.sh '/^  workflow_dispatch/d'
  plant "stacked: the files of the lower branch are tested too" changes.sh 's/\$base\.\.\.\$head/$head^...$head/'
  plant "stacked: a tag with the name origin/master hides no file" ci.yml "s/'refs.remotes.origin/'origin/"
  plant "stacked: ci.yml checks the base right before the filter" ci.yml '/run: ci.base-check.sh/d'
  plant "stacked: ci.yml checks the base right before the filter" ci.yml '/name: A pull request on another branch/a\        continue-on-error: true'
  plant "stacked: the base has a repair that the branch does not have" base-check.sh 's/^    exit 1$/    exit 0/'
  plant "stacked: an older commit of master is fine" base-check.sh 's/^  exit$/  true/'
  plant "review: a run by the clock" review-list.sh 's/$1 == schedule || //'
  plant "the rules of the secret scan start the tests of the scans" changes.paths '/^place .gitleaks.toml/s/ scan-tests//'
  plant "a sandbox module needs the cluster" changes.paths '/^place sandbox-k8s/s/ cluster//'
  plant "the realm of Keycloak" changes.paths '/^extra deploy\/keycloak/s/ keycloak-update//'
  plant "the end of a vault after a test starts its proof" changes.paths '/^extra e2e.fixtures.vaultUser.ts/d'
  plant "the limit of open vaults starts the proof" changes.paths '/OpenVaults.java/d'
  plant "the script of the browser set starts the proof" changes.paths '/^extra ci.browser-set.sh/d'
  plant "the chart" changes.paths '/^extra deploy\/helm\/docvault/d'
  plant "a new tool for the cluster runs its tests again" changes.paths '/^extra ci\/tools.lock/s/ chart-install//'
  plant "the file of Calico runs the tests of the cluster" changes.paths '/^extra ci\/calico.yaml/s/ chart-install//'
  plant "the gateway needs the cluster and tests docproc" changes.paths '/^place gateway/d'
  plant "the lock file of the plugins in the settings" changes.paths '/^extra .*settings-gradle.lockfile  dependency-scan/d'
  plant "the list of foreign images" changes.paths '/^extra deploy\/images.lock/d'
  plant "the test values of the keys also test the UI" changes.paths '/^extra vault-crypto/d'
  plant "the crypto of Java also tests docproc" changes.paths '/^extra vault-crypto\/ /d'
  plant "the gateway needs the cluster and tests docproc" changes.paths '/^extra gateway/d'
  plant "the hashes of the Java libraries" changes.paths '/^extra gradle\/  *docproc/d'
  plant "the database roles" changes.paths '/^extra deploy\/postgres/d'
  plant "the realm of Keycloak" changes.paths '/^extra deploy\/keycloak/d'
  plant "the scripts of ops-tools" changes.paths '/^extra deploy\/ops/d'
  plant "the decisions about a restore also test the database" changes.paths '/^extra docs\/spec\/09/d'
  plant "the SQL after a restore" changes.paths '/^extra deploy\/ops\/\*/d'
  plant "the images of the local stack" changes.paths '/^extra deploy\/images\//d'
  plant "the first start of the local stack" changes.paths '/^extra deploy\/local/d'
  plant "a script with a self-test starts it" changes.paths '/^extra ci\/watch.sh/d'
  plant "a tool with a self-test starts it" changes.paths '/^extra tools\/changelog/d'
  plant "a made file" changes.paths '/^extra testdata\/made/d'
  plant "the gate tests everything" changes.paths '/^extra ci\/gate.sh/d'
  plant "a row without names is refused" changes.sh '/-n $rest/d'
  plant "a list of names without a name is refused" changes.sh '/-n $first/d'
  plant "review: files that decide about the checks" review-list.sh "s/ ':(top)ci'//"
  plant "the build file of a module" changes.paths '/^extra \*\*\/build.gradle.kts/d'
  plant "needs: a job is not in the list" gate-needs.sh 's/^  exit 1$/  exit 0/'
  plant "needs: a job is only in a comment of the list" gate-needs.sh '/sub(.*#/d'
  plant "gate: a red job" gate.sh 's/then exit 1; fi/then exit 0; fi/'
  plant "gate: a red step that may continue" gate.sh 's/.value.outcome/.value.conclusion/'
  plant "gate: a cancelled job" gate.sh 's/if $result == "success"/if ($result == "success" or $result == "cancelled")/'
  plant "gate: a skipped job that has work" gate.sh 's/ and $switch\[.key\] == "false"//'
  plant "faults: as many at the same time as cores, never more" planted-faults.sh 's/builtin jobs/jobs/'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
