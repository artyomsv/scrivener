#!/usr/bin/env bash
# Tests ci/official-samples.sh without a network: a small program takes the place of curl.
# First the script must pass all cases. Then each planted fault in a copy of the script must turn
# the named case red, so a case that tests nothing is found.
#
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$name".
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
script=${SCRIPT:-$(dirname "$self")/official-samples.sh}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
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

# The answer of a server is the file with the last part of the address as its name. A server without the
# file gives an error, and the address "silent.pdf" gives no answer. The addresses go into a log.
mkdir "$work/bin" "$work/server"
cat >"$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
while [[ $# -gt 1 ]]; do
  if [[ $1 == --output ]]; then out=$2; fi
  shift
done
echo "${1##*/}" >>"$SERVER/log"
[[ $1 != */silent.pdf ]] || exit 28
[[ -f $SERVER/${1##*/} ]] || exit 22
cp "$SERVER/${1##*/}" "$out"
STUB
chmod +x "$work/bin/curl"
echo "TEST-a" >"$work/server/a.pdf"
echo "TEST-b" >"$work/server/b.pdf"
hash_of() {
  local sum
  sum=$(sha256sum <"$1")
  echo "${sum%% *}"
}
hash_a=$(hash_of "$work/server/a.pdf")
hash_b=$(hash_of "$work/server/b.pdf")
good_a="| \`a.pdf\` | 2 | 1970-01-01 | no | \`$hash_a\` | <https://test.invalid/a.pdf> |"
silent_a=${good_a/a.pdf>/silent.pdf>}
good_b="| \`b.pdf\` | 3 | 1970-01-01 | no | \`$hash_b\` | <https://test.invalid/b.pdf> |"

repo=$work/repo
list() { # row...; makes a new repository with this list
  rm -rf "$repo" "$work/out"
  mkdir -p "$repo/ci" "$repo/testdata/official" "$repo/.github/workflows"
  git init -q "$repo"
  cp "$script" "$repo/ci/official-samples.sh"
  echo "# TEST" >"$repo/.github/workflows/official-samples.yml"
  rows "$@"
}
rows() { # row...; the list of now
  {
    printf '# TEST\n\n| File | Key amounts |\n|---|---|\n'
    [[ $# -eq 0 ]] || printf '%s\n' "$@"
  } >"$repo/testdata/official/SOURCES.md"
}
store() { # name; puts a file into Git
  echo TEST >"$repo/testdata/official/$1"
  git -C "$repo" add "testdata/official/$1"
}
commit() { # prints its ID
  git -C "$repo" add -A
  git -C "$repo" -c user.name=TEST -c user.email=test@test.invalid commit -q -m TEST
  git -C "$repo" rev-parse HEAD
}
run() { # argument...; prints the exit code and the last line. The whole output is in the file "all"
  local out code=0
  rm -f "$work/server/log" "$work/summary"
  out=$(PATH="$work/bin:$PATH" SERVER="$work/server" GITHUB_STEP_SUMMARY="$work/summary" bash "$repo/ci/official-samples.sh" "$@" 2>&1) || code=$?
  echo "$out" >"$work/all"
  echo "$code ${out##*$'\n'}"
}
asked() { # the files that were asked for
  [[ ! -f $work/server/log ]] || paste -sd ' ' "$work/server/log"
}
says() { # title, line that the output must hold
  same "$1" "$2" "$(grep -xF -- "$2" "$work/all" || cat "$work/all")"
}
loaded() {
  local file names=""
  for file in "$work"/out/*; do
    [[ -e $file ]] && names+="${file##*/} "
  done
  echo "$names"
}

test_list() {
  list "$good_a" "$good_b"
  same "the key amounts are added" "0 ok   2 files in the list, 5 key amounts" "$(run check)"
  list
  same "an empty list is refused" "2 official-samples: the list is empty" "$(run check)"
  rm "$repo/testdata/official/SOURCES.md"
  same "a missing list is refused" "2 official-samples: there is no testdata/official/SOURCES.md" "$(run check)"
  list "$good_a" "| \`b.pdf\` | 3 |"
  same "a row without all columns is refused" "1 official-samples: a row is not complete: | \`b.pdf\` | 3 |" "$(run check)"
  list "$good_a" "$good_a"
  same "a file name counts once" "1 official-samples: a.pdf: twice in the list" "$(run check)"
  list "${good_a/| no |/| TEST |}"
  same "the permission is yes or no" '1 official-samples: a.pdf: "In Git" is not yes or no' "$(run check)"
  list "${good_a/| 2 |/| - |}"
  same "a row needs its number of key amounts" "1 official-samples: a.pdf: no number of key amounts" "$(run check)"
  list "${good_a/https:/http:}"
  same "only https is accepted" "1 official-samples: a.pdf: no https address" "$(run check)"
  list "${good_a/a.pdf/..\/a.pdf}"
  same "a file name cannot leave the folder" "1" "$(run check | cut -c1)"
}

test_git() {
  list "$good_a"
  store a.pdf
  same "a file without permission in Git is refused" "1 official-samples: a.pdf is in Git without a permission" "$(run check)"
  list "$good_a"
  store TEST-c.pdf
  same "a file in Git must be in the list" "1 official-samples: TEST-c.pdf is in Git, but not in the list" "$(run check)"
  list "${good_a/| no |/| yes |}"
  store a.pdf
  same "a file with permission may be in Git" "0 ok   1 files in the list, 2 key amounts" "$(run check)"
}

test_load() {
  list "$good_a" "$good_b"
  same "all files are loaded" "0 ok   2 files loaded, 0 not loaded" "$(run load "$work/out")"
  same "the files are in the folder" "a.pdf b.pdf " "$(loaded)"
  list "${good_a/$hash_a/$hash_b}" "$good_b"
  same "a different hash is red" "1 official-samples: 1 of 2 files have a fault" "$(run load "$work/out")"
  says "a different hash is named" "official-samples: a.pdf: different SHA-256, expected $hash_b, actual $hash_a"
  same "only the good file stays" "b.pdf " "$(loaded)"
  list "${good_a/a.pdf>/TEST-missing.pdf>}" "$good_b"
  same "a file that the server does not have is red" "1 official-samples: 1 of 2 files have a fault" "$(run load "$work/out")"
  says "a file that the server does not have is named" "official-samples: a.pdf: the server answers, but does not give the file"
  list "$silent_a" "${good_b/$hash_b/$hash_a}"
  same "a silent server is red" "1 official-samples: 2 of 2 files have a fault" "$(run load "$work/out")"
  says "a silent server is no wrong hash" \
    "official-samples: a.pdf: no answer from the server (curl 28), so the hash was not compared"
  says "a silent server does not hide a wrong hash" \
    "official-samples: b.pdf: different SHA-256, expected $hash_a, actual $hash_b"
  same "a wrong command is refused" "2" "$(run TEST | cut -c1)"
  same "a load without a folder is refused" "2" "$(run load | cut -c1)"
}

# What a pull request loads. In the base the server of a.pdf is silent.
test_base() {
  local base
  list "$silent_a" "$good_b"
  base=$(commit)
  same "an unchanged list loads nothing" "0 ok   0 files loaded, 2 not loaded" "$(run load "$work/out" "$base")"
  says "a row that is not loaded is named" "not loaded: a.pdf, its row is the same as in the base"
  same "without a base the same list is red" "1 official-samples: 1 of 2 files have a fault" "$(run load "$work/out" "")"
  same "without a base each row is loaded" "silent.pdf b.pdf" "$(asked)"

  rows "$silent_a" "${good_b/$hash_b/$hash_a}"
  same "a changed hash is red" "1 official-samples: 1 of 1 files have a fault" "$(run load "$work/out" "$base")"
  says "a changed hash is named" "official-samples: b.pdf: different SHA-256, expected $hash_a, actual $hash_b"
  rows "$silent_a" "$good_b" "${good_a/a.pdf\`/c.pdf\`}"
  same "a new row is loaded" "0 ok   1 files loaded, 2 not loaded" "$(run load "$work/out" "$base")"
  rows "$silent_a" "$good_b" "${silent_a/a.pdf\`/c.pdf\`}"
  same "a new row without an answer is red" "1 official-samples: 1 of 1 files have a fault" "$(run load "$work/out" "$base")"
  says "a new row without an answer is named" \
    "official-samples: c.pdf: no answer from the server (curl 28), so the hash was not compared"
}

# A pull request that changes the script asks for all files. The row of the silent server did not change.
test_silent() {
  local base text="no answer from the server (curl 28), so the hash was not compared"
  list "$silent_a" "$good_b"
  base=$(commit)
  echo "# TEST" >>"$repo/ci/official-samples.sh"
  same "a silent server of an unchanged row is no fault" "0 ok   1 files loaded, 1 not loaded" "$(run load "$work/out" "$base")"
  says "a silent server of an unchanged row is a warning" "::warning title=Official samples::a.pdf: $text"
  same "the summary names the file of the silent server" "- Warning: a.pdf: $text. Its row did not change." \
    "$(cat "$work/summary" 2>/dev/null || true)"
  rows "${silent_a/| 2 |/| 4 |}" "$good_b"
  same "a silent server of a changed row is red" "1 official-samples: 1 of 2 files have a fault" "$(run load "$work/out" "$base")"

  list "$silent_a" "${good_b/$hash_b/$hash_a}"
  base=$(commit)
  echo "# TEST" >>"$repo/ci/official-samples.sh"
  same "a wrong hash of an unchanged row is red" "1 official-samples: 1 of 2 files have a fault" "$(run load "$work/out" "$base")"

  list "$silent_a" "${silent_a/a.pdf\`/c.pdf\`}"
  base=$(commit)
  echo "# TEST" >>"$repo/ci/official-samples.sh"
  same "no answer from any server is red" "1 official-samples: no server gave an answer" "$(run load "$work/out" "$base")"
}

# The server of a.pdf is silent, and a person checked its file.
test_by_hand() {
  local base old today
  today=$(date -u +%F)
  marked() { echo "${silent_a/%> |/>, by hand$1 |}"; }
  list "$(marked " $today")" "$good_b"
  same "a check by hand is good for a silent server" "0 ok   1 files loaded, 1 not loaded" "$(run load "$work/out")"
  same "the server of a check by hand is not asked" "b.pdf" "$(asked)"
  same "the summary has the date of the check by hand" "- a.pdf: its server was not asked. Checked by hand on $today." \
    "$(cat "$work/summary" 2>/dev/null || true)"
  list "$(marked " $(date -u -d "89 days ago" +%F)")" "$good_b"
  same "a check by hand is good for 90 days" "0 ok   1 files loaded, 1 not loaded" "$(run load "$work/out")"
  old=$(date -u -d "91 days ago" +%F)
  list "$(marked " $old")" "$good_b"
  same "an old check by hand is red" "1 official-samples: 1 checks by hand have a fault" "$(run load "$work/out")"
  says "an old check by hand is named" "official-samples: a.pdf: the check by hand of $old is older than 90 days"
  list "$(marked "")"
  same "a check by hand needs a date" '1 official-samples: a.pdf: "by hand" has no date' "$(run check)"
  list "$(marked " 1970-02-31")"
  same "a check by hand needs a real date" '1 official-samples: a.pdf: "by hand" has no date' "$(run check)"
  list "$(marked " $(date -u -d "2 days" +%F)")"
  same "a check by hand is not in the future" '1 official-samples: a.pdf: the date of "by hand" is in the future' "$(run check)"

  old=$(date -u -d "3 days ago" +%F)
  list "$(marked " $old")" "$good_b"
  base=$(commit)
  rows "$(marked " $old" | sed "s/$hash_a/$hash_b/")" "$good_b"
  same "a new hash needs a new check by hand" "1 official-samples: 1 checks by hand have a fault" "$(run load "$work/out" "$base")"
  rows "$(marked " $today")" "$good_b"
  same "a new date is a new check by hand" "0 ok   0 files loaded, 2 not loaded" "$(run load "$work/out" "$base")"

  list "$good_a" "${good_b/$hash_b/$hash_a}"
  same "the command by hand prints the mark" "0 ok   a.pdf: the hash is right. Write behind its address: , by hand $today" \
    "$(run by-hand "$work/out" a.pdf)"
  same "the command by hand asks for one file" "a.pdf" "$(asked)"
  same "a wrong hash by hand is red" "1 official-samples: b.pdf: different SHA-256, expected $hash_a, actual $hash_b" \
    "$(run by-hand "$work/out" b.pdf)"
  same "the command by hand needs a file of the list" "1 official-samples: TEST.pdf is not in the list" \
    "$(run by-hand "$work/out" TEST.pdf)"
}

# Each case must ask the silent server too.
test_all_rows() {
  local base
  list "$silent_a" "$good_b"
  base=$(commit)
  run load "$work/out" "${base//[0-9a-f]/0}" >/dev/null
  same "an unknown base loads all rows" "silent.pdf b.pdf" "$(asked)"
  says "an unknown base is named" "all rows are loaded: the base is not in this repository"
  echo "# TEST" >>"$repo/ci/official-samples.sh"
  run load "$work/out" "$base" >/dev/null
  same "a changed script loads all rows" "silent.pdf b.pdf" "$(asked)"
  git -C "$repo" checkout -q -- ci
  echo "# TEST" >>"$repo/.github/workflows/official-samples.yml"
  run load "$work/out" "$base" >/dev/null
  same "a changed workflow loads all rows" "silent.pdf b.pdf" "$(asked)"
  git -C "$repo" checkout -q -- .github
  sed -i 's/^| File | Key amounts/| File | TEST/' "$repo/testdata/official/SOURCES.md"
  run load "$work/out" "$base" >/dev/null
  same "other columns load all rows" "silent.pdf b.pdf" "$(asked)"
  git -C "$repo" rm -q --cached testdata/official/SOURCES.md
  git -C "$repo" -c user.name=TEST -c user.email=test@test.invalid commit -q -m TEST
  run load "$work/out" "$(git -C "$repo" rev-parse HEAD)" >/dev/null
  same "a base without a list loads all rows" "silent.pdf b.pdf" "$(asked)"
}

plant() { # title of the case that must turn red, sed command
  local copy=$work/fault.sh out code=0
  sed "$2" "$script" >"$copy"
  if cmp -s "$copy" "$script"; then
    same "planted fault: $1" "a changed script" "the sed command changed nothing"
    return
  fi
  out=$(SCRIPT=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

test_list
test_git
test_load
test_base
test_silent
test_by_hand
test_all_rows
if [[ -z ${SCRIPT:-} ]]; then
  plant "a different hash is red" 's/\$actual != /$actual == TEST \&\& $actual != /'
  plant "a changed hash is red" 's/\$actual != /$actual == TEST \&\& $actual != /'
  plant "only the good file stays" 's/rm -f "\$file.part"/true/'
  plant "a file that the server does not have is red" 's/ || code=\$?$/ || return 0/'
  plant "a silent server is no wrong hash" 's/echo "$name: no answer from the server .*/echo "$name: different SHA-256"/'
  plant "a silent server does not hide a wrong hash" 's/^      faults=.*/&; break/'
  plant "without a base the same list is red" 's/^      faults=.*/      true/'
  plant "a new row without an answer is red" 's/^      faults=.*/      true/'
  plant "a silent server of an unchanged row is no fault" 's/\$code -eq 3 /$code -eq 4 /'
  plant "the summary names the file of the silent server" '/GITHUB_STEP_SUMMARY/d'
  plant "a silent server of a changed row is red" 's/\$code -eq 3 \]\] && grep .*; then/$code -eq 3 ]]; then/'
  plant "a wrong hash of an unchanged row is red" 's/\[\[ \$code -eq 3 \]\] && //'
  plant "without a base the same list is red" 's/^    echo "there is no base.*/&; cp "$list" "$2"/'
  plant "no answer from any server is red" 's/ || stop 1 "no server gave.*/ || true/'
  plant "the server of a check by hand is not asked" 's/if \[\[ -n ${by_hand\[i\]} \]\]/if false/'
  plant "the summary has the date of the check by hand" '/its server was not asked/d'
  plant "an old check by hand is red" 's/ -gt $max_days / -gt 999999 /'
  plant "a check by hand is good for 90 days" 's/^max_days=90/max_days=9/'
  plant "a check by hand needs a date" 's/^      if \[\[ ! $mark =~ .*/      if false; then/'
  plant "a check by hand needs a real date" 's/ || ! date -u -d "$mark" .*/; then/'
  plant "a check by hand is not in the future" 's/ || stop 1 .* is in the future"/ || true/'
  plant "a new hash needs a new check by hand" 's/if \[\[ $before == .*/if false; then/'
  plant "a wrong hash by hand is red" 's/\(fault=$(load_one "$number" "$1")\) ||.*/\1 || true/'
  plant "a new row is loaded" 's/ \&\& grep -qxF .*; then/; then/'
  plant "an unchanged list loads nothing" 's/if \[\[ -z \$why \]\] \&\&/if false \&\&/'
  plant "a row that is not loaded is named" '/echo "not loaded: /d'
  plant "without a base each row is loaded" 's/^    echo "there is no base.*/    cp "$list" "$2"/'
  plant "an unknown base loads all rows" 's/^    echo "the base is not in.*/    git -C "$root" show "HEAD:$place\/SOURCES.md" >"$2"/'
  plant "a changed script loads all rows" 's/^rules=(ci[^ ]* /rules=(/'
  plant "a changed workflow loads all rows" 's/^\(rules=(ci[^ ]*\) .*/\1)/'
  plant "other columns load all rows" 's/^    echo "the columns.*/    true/'
  plant "a base without a list loads all rows" 's/^    echo "the base has no list"/    cp "$list" "$2"/'
  plant "a row without all columns is refused" 's/|| stop 1 "a row is not complete.*/|| continue/'
  plant "a file without permission in Git is refused" 's/== yes \]\] || stop 1 .*/== yes ]] || true/'
  plant "a file in Git must be in the list" 's/|| stop 1 "\$name is in Git, but.*/|| continue/'
  plant "an empty list is refused" 's/|| stop 2 "the list is empty"/|| true/'
  plant "only https is accepted" 's/\^https:/^https?:/'
  plant "a file name counts once" 's/if listed "\$name"/if false/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
