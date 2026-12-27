#!/usr/bin/env bash
# Looks for faults in our own code with Semgrep: the rule sets p/default and p/secrets, and our own
# rules in ci/semgrep/ (part 09, section 6). Reads only what is in the commit HEAD.
#
#   ci/semgrep.sh pull_request <base>   red for a finding that is new since the branch left <base>
#   ci/semgrep.sh push <before>         red for a finding that <before> does not have
#   ci/semgrep.sh schedule <any>        shows every finding and is green
#   ci/semgrep.sh all                   the same as the clock, for a start by hand
#
# An exception is a comment on the line, or on the line before it, with the ID of the rule and a
# reason. Its form:   nosemgrep: the-id-of-the-rule and the reason
# Exit code 0: nothing new. 1: a finding, or an exception without ID or reason. 2: no complete scan.
set -euo pipefail

folder=$(cd "$(dirname "$0")" && pwd)
root=$(git rev-parse --show-toplevel)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "semgrep: $1" >&2
  exit 2
}

case "${1:-}/$#" in
  pull_request/2 | push/2) gate=yes ;;
  schedule/2 | all/1) gate=no ;;
  *) fail "usage: $0 pull_request|push|schedule|all [commit]" ;;
esac

# Without an ID, the comment switches off every rule. "[n]" keeps this line out of its own search.
bad_exceptions() {
  local all code=0
  all=$(git -C "$root" grep -nIiE '(^|[^a-z0-9])[n]osem' HEAD -- ':!*.md' ':!design/') || code=$?
  [[ $code -le 1 ]] || fail "cannot search for exceptions"
  grep -vE '[n]osemgrep: [A-Za-z0-9._-]+(,[A-Za-z0-9._-]+)* +.*[A-Za-z]{3}' <<<"$all" | grep . || true
}

# A copy with the full history: Semgrep writes into the folder when it looks at the base.
copy_repository() {
  git init -q --object-format="$(git -C "$root" rev-parse --show-object-format)" "$work/code"
  # No clean-up in the background, because this copy is deleted at the end.
  git -C "$work/code" -c maintenance.auto=false fetch -q --no-tags "$root" '+refs/*:refs/copy/*' '+HEAD:refs/copy-of-head'
  git -C "$work/code" -c advice.detachedHead=false checkout -q refs/copy-of-head
}

image=$(awk '$1 == "semgrep" { print $3 }' "$folder/../deploy/images.lock")
[[ $image == *@sha256:* ]] || fail "no image in deploy/images.lock"
(copy_repository) || fail "cannot copy the repository"

"$folder/foreign-images.sh" semgrep || fail "cannot load $image"

options=()
if [[ $gate == yes ]]; then
  # In the real folder, because the copy has no "refs/remotes/origin/master".
  if base=$(git -C "$root" rev-parse --verify --quiet --end-of-options "$2^{commit}") &&
    { [[ $1 == push ]] || base=$(git -C "$root" merge-base "$base" HEAD); }; then
    options=(--baseline-commit "$base")
  else
    echo "semgrep: there is no commit '$2' here, so every finding counts"
  fi
fi

mkdir "$work/out"
code=0
# The own user, so that the shell can delete the copy later. --x-ignore-semgrepignore-files also
# switches off the built-in list, which leaves out each folder with the name "test". ci/calico.yaml is not our
# code: ci/test-cluster.sh compares it with its hash, and only the test cluster of CI gets it.
docker run --rm --user "$(id -u):$(id -g)" --cap-drop ALL --security-opt no-new-privileges \
  --volume "$work/code:/code" --volume "$folder/semgrep:/rules:ro" --volume "$work/out:/out" --workdir /code \
  --env HOME=/tmp --env GIT_CONFIG_COUNT=1 --env GIT_CONFIG_KEY_0=safe.directory --env GIT_CONFIG_VALUE_0='*' \
  "$image" semgrep scan --metrics off --disable-version-check --oss-only --quiet \
  --config p/default --config p/secrets --config /rules --x-ignore-semgrepignore-files --exclude /design --exclude /ci/calico.yaml \
  --json --output /out/result.json "${options[@]}" . >"$work/log" 2>&1 || code=$?
if [[ $code -ne 0 || ! -s $work/out/result.json ]]; then
  cat "$work/log" >&2
  fail "Semgrep ended with exit code $code"
fi

result=$work/out/result.json
# A file that Semgrep cannot read in full is only a note: its parser does not know each new syntax.
jq --raw-output '.errors[] | "note \(.level): \(.path // "-"): \(.type | if type == "array" then .[0] else . end)"' \
  "$result" | sort | uniq -c
if jq --exit-status 'any(.errors[]; .level == "error")' "$result" >/dev/null; then
  jq '.errors[] | select(.level == "error") | .message' "$result" >&2
  fail "a rule or a file stopped the scan"
fi
# The line itself is not printed: it can hold a secret.
jq --raw-output '.results[] | "FOUND \(.path):\(.start.line): \(.check_id) (\(.extra.severity))\n      \(.extra.message | gsub("\\s+"; " ") | .[:300])"' "$result"
count=$(jq '.results | length' "$result")
scanned=$(jq '.paths.scanned | length' "$result")

red=0
bad=$(bad_exceptions)
if [[ -n $bad ]]; then
  echo "RED  an exception needs the ID of the rule and a reason:"
  cut -c 1-200 <<<"$bad"
  red=1
fi
if [[ $gate == no ]]; then
  [[ $scanned -gt 0 ]] || fail "no file was scanned"
  echo "semgrep: $scanned files, $count findings in all"
  [[ $count -eq 0 ]] || echo "::warning title=Semgrep::$count findings in all. A person looks at them"
else
  echo "semgrep: $scanned files, $count findings that count"
  [[ $count -eq 0 ]] || red=1
fi
exit "$red"
