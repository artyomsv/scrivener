#!/usr/bin/env bash
# Tests ci/picture-list.sh with small made files. Needs only bash and awk. Then each planted fault in a copy of
# the script must turn the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$name".
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
script=${PICTURES:-$(dirname "$self")/picture-list.sh}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
list=$work/build/list
folder=$work/report/pictures
red_test=$work/report/TEST-case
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

all="login-code-de-dark login-code-en-phone login-password-de-dark p02-words-320-de reference-p02-step3-desktop-dark reference-p02-step3-phone-light reference-p23-one-desktop-light"

fresh() { # The folder of the pull request, equal to the one of master
  local name
  rm -rf "$folder"
  mkdir -p "$folder"
  for name in $all; do echo "TEST $name" >"$folder/$name.png"; done
}

drop() { # title, exit code, the names that must stay
  local code=0
  "$script" drop "$folder" "${use:-$list}" >"$work/out" 2>"$work/log" || code=$?
  same "$1" "exit $2: $3" "exit $code: $(find "$folder" -name '*.png' -printf '%f\n' | sed 's/\.png$//' | LC_ALL=C sort | xargs)"
}

fresh
same "a list of master" "picture-list: wrote 7 pictures" "$(GITHUB_RUN_ID=12345 "$script" write "$folder" "$list")"
mkdir "$red_test"
touch "$red_test/test-failed-1.png" "$red_test/trace.zip"
drop "equal pictures are deleted" 0 ""
same "the trace and the last picture of a red test stay" "test-failed-1.png trace.zip" "$(find "$red_test" -type f -printf '%f\n' | LC_ALL=C sort | xargs)"
same "the summary has the number and the run" \
  "7 of 7 pictures belong to pages that are equal on master, so they are left out. They are in [this run](https://github.com/artyomsv/scrivener/actions/runs/12345)." \
  "$(<"$work/out")"

summary() { same "$1" "$2" "$(sed 's/.*actions.runs.[0-9]*). *//' "$work/out")"; } # title, the text behind the run
fresh
echo TEST >"$folder/reference-p02-step3-phone-light.png"
drop "one different picture keeps its page, also dark" 0 \
  "p02-words-320-de reference-p02-step3-desktop-dark reference-p02-step3-phone-light"
summary "the summary names each different picture" "Different: reference-p02-step3-phone-light."
fresh
echo TEST >"$folder/login-code-en-phone.png"
drop "a page without a number is its name" 0 "login-code-de-dark login-code-en-phone"
fresh
echo TEST >"$folder/reference-p02-new-desktop-light.png"
drop "a new picture keeps its page" 0 \
  "p02-words-320-de reference-p02-new-desktop-light reference-p02-step3-desktop-dark reference-p02-step3-phone-light"
summary "the summary names a new picture" "New: reference-p02-new-desktop-light."
fresh
rm "$folder/p02-words-320-de.png"
drop "a missing picture keeps its page" 0 "reference-p02-step3-desktop-dark reference-p02-step3-phone-light"
summary "the summary names a missing picture" "Missing: p02-words-320-de."
fresh
mv "$folder/login-password-de-dark.png" "$folder/TEST name.png"
drop "a picture with another form of name stays" 0 "TEST name"
fresh
for name in $all; do echo TEST >"$folder/$name.png"; done
drop "all pictures are different" 0 "$all"
same "then the summary says that none is left out" yes "$([[ $(<"$work/out") == "0 of 7 pictures "* ]] && echo yes)"

fresh
use=$work/no-list drop "no list" 0 "$all"
same "the summary says that there is no list" "No picture is left out: there is no list of master." "$(<"$work/out")"
bad() { # title, sed command for the list
  sed "$2" "$list" >"$work/bad"
  if cmp -s "$list" "$work/bad"; then same "$1" "a changed list" "the sed command changed nothing"; fi
  fresh
  use=$work/bad drop "$1" 0 "$all"
}
bad "a list without its end" '$d'
bad "a list with a missing line" '3d'
bad "a list with a second line for a picture" '3h;4g'
bad "a list with a short hash" '3s/^.//'
bad "a list with a path in a name" '3s/ / ..\/pictures\//'
bad "a list with two points in a name" '3s/\.png/..png/'
bad "a list with another first line" '1s/^pictures 1/pictures 2/'
bad "a list with text behind the end" '$s/$/\nTEST/'
bad "a list that is too old" "1s/[0-9]*\$/$(($(date -u +%s) - 5 * 86400 - 60))/"
bad "a list from the future" "1s/[0-9]*\$/$(($(date -u +%s) + 3600))/"
: >"$work/bad"
fresh
use=$work/bad drop "an empty list" 0 "$all"

rm -rf "$folder"
rm "$list"
code=0
GITHUB_RUN_ID=12345 "$script" write "$folder" "$list" >"$work/out" 2>&1 || code=$?
same "no picture makes no list" "exit 0, no list" "exit $code, $([[ -e $list ]] && echo list || echo no list)"

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, sed command

find_fault() { # as for "plant"
  local copy out code=0
  copy=$(mktemp "$work/copy.XXXXXX")
  sed "$2" "$script" >"$copy"
  chmod +x "$copy"
  if cmp -s "$copy" "$script"; then
    echo "the sed command changed nothing"
    return
  fi
  out=$(PICTURES=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

if [[ -z ${PICTURES:-} ]]; then
  plant "equal pictures are deleted" 's/do rm "$folder/do true "$folder/'
  plant "the trace and the last picture of a red test stay" 's/do rm "$folder\/$name"/do rm -rf "$folder\/..\/TEST-case" "$folder\/$name"/'
  plant "a picture with another form of name stays" 's/^    while read -r name; do rm /    rm -f "$folder"\/*" "*.png\n&/'
  plant "one different picture keeps its page, also dark" 's/differs\[page($2)\] = 1/differs[$2] = 1/'
  plant "a page without a number is its name" 's/^        while (sub.*//'
  plant "a new picture keeps its page" 's/!($2 in theirs) || /($2 in theirs) \&\& /'
  plant "a missing picture keeps its page" 's/^        for (name in theirs) .*//'
  plant "the summary names a new picture" 's/different new missing/different missing/'
  plant "the summary names a missing picture" 's/different new missing/different new/'
  plant "the summary names each different picture" 's/different new missing/new missing/'
  plant "a list with a path in a name" 's/ || $0 !~ .*length/ || length/; s/^      $0 !~ .*length($1) != 64/      length($1) != 64/'
  plant "no list" 's/keep_all "there is no list of master"/exit 1/'
  plant "the summary says that there is no list" 's/^  echo "No picture is left out.*//'
  plant "a list without its end" 's/ || !ended / /'
  plant "a list with a missing line" 's/if ($2 != NR - 2) bad = 1; //'
  plant "a list with a second line for a picture" 's/ || seen\[$2\]++//'
  plant "a list with a short hash" 's/ || length($1) != 64//'
  plant "a list with another first line" 's/pictures 1 \[0-9\]+ /pictures [0-9]+ [0-9]+ /'
  plant "a list with text behind the end" 's/^      ended || NF > 2 .*//; s/^      $0 !~ .*//'
  plant "a list that is too old" 's/^max_days=.*/max_days=50/'
  plant "a list from the future" 's/$age -ge 0 && //'
  plant "no picture makes no list" 's/$count -eq 0/$count -eq 9/'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
