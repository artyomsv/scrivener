#!/usr/bin/env bash
# Shows that no required check is only a function of GitHub, so the checks stay when the repository
# becomes private (part 11, section 12). Reads ci/required-checks, all workflows and own actions.
# The rules are in ci/private-mode.jq.
#
# Exit code 0: each required check has its scripts in ci/. 1: one has not. 2: the check did not run.
set -euo pipefail
tools=$(cd "$(dirname "$0")" && pwd)
cd "${DOCVAULT_ROOT:-$tools/..}"

fail() {
  echo "private-mode-check: $1" >&2
  exit 2
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
yq=$("$tools/load-tool.sh" yq) || fail "no yq"

read_files() { # pattern... Prints {"file": <path>, "content": <YAML as JSON>} for each file in Git
  local files file
  files=$(git ls-files -- "$@") || return
  while IFS= read -r file; do
    [[ -n $file ]] || continue
    "$yq" --output-format json 'explode(.)' "$file" | jq --arg file "$file" '{file: $file, content: .}' || return
  done <<<"$files"
}
read_files ':(glob).github/workflows/*.yml' ':(glob).github/workflows/*.yaml' >"$work/workflows" ||
  fail "a workflow cannot be read"
read_files ':(glob).github/actions/*/action.yml' ':(glob).github/actions/*/action.yaml' >"$work/actions" ||
  fail "an own action cannot be read"
# Only files that can be started.
git ls-files --stage -- ci | sed -n 's/^100755 [^\t]*\t//p' >"$work/scripts"

report=$(
  jq --null-input --raw-output --from-file "$tools/private-mode.jq" \
    --rawfile rows ci/required-checks --rawfile scripts "$work/scripts" \
    --slurpfile workflows "$work/workflows" --slurpfile actions "$work/actions"
) || fail "cannot compare the checks with their scripts"
[[ -n $report ]] || fail "no required check was compared"
echo "$report"
if grep -q '^RED' <<<"$report"; then exit 1; fi
