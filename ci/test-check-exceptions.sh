#!/usr/bin/env bash
# Tests ci/check-exceptions.sh with planted findings and entries. Then each planted fault in a copy
# of the script must turn the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the names of jq.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
script=${SCRIPT:-$(dirname "$self")/check-exceptions.sh}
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

day() { # days from now
  date --utc --date "$1 days" +%F
}

entry() { # id, where, until, reason
  printf -- '- id: %s\n  where: %s\n  until: %s\n  reason: %s\n' "$1" "$2" "$3" "${4-TEST-reason}"
}

check() { # title, exit code, text in the output, entries
  local code=0 out
  printf '%s\n' "$4" >"$work/entries.yaml"
  out=$("$script" "$work/entries.yaml" "$work/findings.json" 2>&1) || code=$?
  if grep -qF -- "$3" <<<"$out"; then out=$3; fi
  same "$1" "exit $2, $3" "exit $code, $out"
}

one='[{"ids": ["TEST-ADVISORY-0000", "TEST-OTHER-NAME"], "where": "TEST-a", "text": "TEST-finding"}]'
id=TEST-ADVISORY-0000

echo "$one" >"$work/findings.json"
check "a finding without an exception" 1 "RED  TEST-a: TEST-finding" "[]"
check "a finding with an exception" 0 "ok   TEST-a: TEST-finding. Exception until $(day 1)" "$(entry $id TEST-a "$(day 1)")"
check "the other name of the finding" 0 "ok   TEST-a: TEST-finding" "$(entry TEST-OTHER-NAME TEST-a "$(day 1)")"
check "the last day counts" 0 "ok   TEST-a: TEST-finding" "$(entry $id TEST-a "$(day 0)")"
check "an exception past its date" 1 "$id in TEST-a: ended on $(day -1)" "$(entry $id TEST-a "$(day -1)")"
check "an exception of 90 days" 0 "ok   TEST-a: TEST-finding" "$(entry $id TEST-a "$(day 90)")"
check "an exception of 91 days" 1 "more than 90 days from now" "$(entry $id TEST-a "$(day 91)")"
check "a day that does not exist" 1 "until is no date" "$(entry $id TEST-a 2026-02-30)"
check "a word and no day" 1 "until is no date" "$(entry $id TEST-a never)"
check "an exception for another folder" 1 "$id in TEST-b: the scan does not find this" "$(entry $id TEST-b "$(day 1)")"
check "the finding stays when the folder is another one" 1 "RED  TEST-a: TEST-finding" "$(entry $id TEST-b "$(day 1)")"
check "a second entry for the same finding" 1 "there are two entries" \
  "$(entry $id TEST-a "$(day 1)")"$'\n'"$(entry $id TEST-a "$(day 2)")"
check "no reason" 1 "needs id, where, reason and until" "$(entry $id TEST-a "$(day 1)" '""')"
check "one more key" 1 "and nothing else" "$(entry $id TEST-a "$(day 1)")"$'\n  TEST-key: TEST'
check "a missing key" 1 "needs id, where, reason and until" "$(entry $id TEST-a "$(day 1)" | grep -v until)"
check "a file that is no list" 2 "cannot compare" "id: $id"
check "a file that is no YAML" 2 "cannot read" "- [TEST"

echo "[]" >"$work/findings.json"
check "nothing found and no entry" 0 "" "[]"
check "a file with only comments" 0 "" "# TEST"
check "an exception that nothing needs" 1 "the scan does not find this, delete the entry" "$(entry $id TEST-a "$(day 1)")"
echo '{"TEST": 1}' >"$work/findings.json"
check "findings that are no list" 2 "cannot compare" "[]"

plant() { # title of the case that must turn red, sed command
  local out code=0 copy=$work/copy
  mkdir -p "$copy"
  cp "$(dirname "$script")"/{load-tool.sh,tools.lock} "$copy"
  sed "$2" "$script" >"$copy/check-exceptions.sh"
  chmod +x "$copy/check-exceptions.sh"
  if cmp -s "$script" "$copy/check-exceptions.sh"; then
    same "planted fault: $1" "a changed script" "the sed command changed nothing"
    return
  fi
  out=$(SCRIPT=$copy/check-exceptions.sh "$self" 2>&1) || code=$?
  # The second case shows that the copy still works.
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" && grep -qxF "ok   a finding without an exception" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

if [[ -z ${SCRIPT:-} ]]; then
  plant "an exception past its date" 's/(.until | day) < $today/false/'
  plant "the last day counts" 's/(.until | day) < $today/(.until | day) <= $today/'
  plant "an exception of 91 days" 's/^max_days=90/max_days=91/'
  plant "an exception of 90 days" 's/^max_days=90/max_days=89/'
  plant "an exception that nothing needs" 's/if any($findings\[\]; fits($entry)) | not/if false/'
  plant "the finding stays when the folder is another one" 's/.where == $entry.where and any/any/'
  plant "one more key" 's/keys != \["id", "reason", "until", "where"\]/false/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
