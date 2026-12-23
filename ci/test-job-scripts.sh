#!/usr/bin/env bash
# Tests ci/changes.sh and ci/gate.sh without GitHub. Needs bash, git and jq.
# First the scripts must pass all cases. Then each planted fault in a copy of the scripts must
# turn the named case red, so a case that tests nothing is found.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
scripts=${SCRIPTS:-$(dirname "$self")}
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
gate() { # JSON
  local code=0
  "$scripts/gate.sh" <<<"$1" >/dev/null 2>&1 || code=$?
  echo "exit $code"
}

everything="java-fast java-services ui docproc images cluster semgrep dependency-scan licence-check private-mode-check"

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
  same "design and changelog give no work" "" "$(files pull_request design/a.svg changelog.d/none-TEST.md releases.json)"
  same "a Java module" "java-fast java-services images semgrep" "$(files pull_request vault-service/src/TEST.java)"
  same "a Markdown file inside a module is an image input" "java-fast java-services images semgrep" "$(files pull_request agent/TEST.md)"
  same "the job contract also tests docproc" "java-fast java-services docproc images semgrep" "$(files pull_request job-contract/TEST.json)"
  same "a sandbox module needs the cluster" "java-fast java-services images cluster semgrep" "$(files pull_request sandbox-k8s/TEST.java)"
  same "the UI" "java-fast ui images semgrep" "$(files pull_request ui/src/TEST.ts)"
  same "a lock file adds two scans" "java-fast ui images semgrep dependency-scan licence-check" "$(files pull_request ui/package-lock.json)"
  same "the chart" "java-fast images cluster semgrep" "$(files pull_request deploy/helm/docvault/values.yaml)"
  same "two paths are added together" "java-fast ui docproc images semgrep" "$(files pull_request ui/TEST.ts docproc/TEST.py)"
  same "the job filter tests everything" "$everything" "$(files pull_request ci/changes.paths)"
  same "a push with an image input runs every scan" "java-fast ui images semgrep dependency-scan licence-check private-mode-check" "$(files push ui/src/TEST.ts)"
  same "a push with only documents runs no scan" "java-fast" "$(files push docs/TEST.md)"
  same "an unknown event is refused" "exit 2" "$(files TEST-event docs/a.md)"
  same "no arguments are refused" "exit 2" "$(on)"
}

test_commits() {
  local zero=0000000000000000000000000000000000000000000000000000000000000000
  local start main branch moved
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
  same "gate: a red job changes switches nothing off" "exit 1" \
    "$(gate '{"changes":{"result":"failure","outputs":{"ui":"false"}},"ui":{"result":"skipped"}}' )"
  same "gate: a red job does not hide behind a green one" "exit 1" "$(gate '{"TEST-a":{"result":"failure"},"TEST-b":{"result":"success"}}')"
  same "gate: a job without a result" "exit 1" "$(gate '{"TEST-a":{}}')"
  same "gate: an unknown result" "exit 1" "$(gate '{"TEST-a":{"result":"TEST-new"}}')"
  same "gate: no jobs" "exit 2" "$(gate '{}')"
  same "gate: empty input" "exit 2" "$(gate '')"
  same "gate: broken input" "exit 2" "$(gate '{"TEST-a":')"
}

plant() { # title of the case that must turn red, script, sed command
  local copy=$work/fault out code=0
  rm -rf "$copy"
  mkdir "$copy"
  cp "$scripts/changes.sh" "$scripts/changes.paths" "$scripts/gate.sh" "$copy"
  sed "$3" "$copy/$2" >"$copy/new"
  if cmp -s "$copy/new" "$copy/$2"; then
    same "planted fault: $1" "a changed $2" "the sed command changed nothing"
    return
  fi
  cat "$copy/new" >"$copy/$2" # keeps the file mode
  out=$(SCRIPTS=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

test_paths
test_commits
test_gate
if [[ -z ${SCRIPTS:-} ]]; then
  plant "an unknown path switches on everything" changes.sh 's/everything "unknown path.*/true/'
  plant "a lock file in an unknown folder is unknown" changes.sh 's/\[\[ .* == extra \]\] || known=yes/known=yes/'
  plant "a push with a zero ID switches on everything" changes.sh 's/everything "there is no commit before"/true/;s/everything "the list of files is empty"/true/'
  plant "a moved file counts at its old place" changes.sh 's/ --no-renames//'
  plant "a pull request ignores later work on master" changes.sh 's/\$base\.\.\.\$head/$base..$head/'
  plant "a sandbox module needs the cluster" changes.paths '/^place sandbox-k8s/s/ cluster//'
  plant "gate: a red job" gate.sh 's/then exit 1; fi/then exit 0; fi/'
  plant "gate: a cancelled job" gate.sh 's/if $result == "success"/if ($result == "success" or $result == "cancelled")/'
  plant "gate: a skipped job that has work" gate.sh 's/ and $switch\[.key\] == "false"//'
  plant "gate: a red job changes switches nothing off" gate.sh 's/if .changes.result == "success"/if true/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
