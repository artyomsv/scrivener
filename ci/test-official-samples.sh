#!/usr/bin/env bash
# Tests ci/official-samples.sh without a network: a small program takes the place of curl.
# First the script must pass all cases. Then each planted fault in a copy of the script must turn
# the named case red, so a case that tests nothing is found.
#
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$name".
set -euo pipefail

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

# The answer of a server is the file with the last part of the address as its name.
mkdir "$work/bin" "$work/server"
cat >"$work/bin/curl" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
while [[ $# -gt 1 ]]; do
  if [[ $1 == --output ]]; then out=$2; fi
  shift
done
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
good_b="| \`b.pdf\` | 3 | 1970-01-01 | no | \`$hash_b\` | <https://test.invalid/b.pdf> |"

repo=$work/repo
list() { # row...; makes a new repository with this list
  rm -rf "$repo" "$work/out"
  mkdir -p "$repo/ci" "$repo/testdata/official"
  git init -q "$repo"
  cp "$script" "$repo/ci/official-samples.sh"
  {
    printf '# TEST\n\n| File | Key amounts |\n|---|---|\n'
    [[ $# -eq 0 ]] || printf '%s\n' "$@"
  } >"$repo/testdata/official/SOURCES.md"
}
store() { # name; puts a file into Git
  echo TEST >"$repo/testdata/official/$1"
  git -C "$repo" add "testdata/official/$1"
}
run() { # argument...; prints the exit code and the last line
  local out code=0
  out=$(PATH="$work/bin:$PATH" SERVER="$work/server" bash "$repo/ci/official-samples.sh" "$@" 2>&1) || code=$?
  echo "$code ${out##*$'\n'}"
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
  same "all files are loaded" "0 ok   b.pdf" "$(run load "$work/out")"
  same "the files are in the folder" "a.pdf b.pdf " "$(loaded)"
  list "${good_a/$hash_a/$hash_b}" "$good_b"
  same "a different hash stops the loader" \
    "1 official-samples: a.pdf: different SHA-256, expected $hash_b, actual $hash_a" "$(run load "$work/out")"
  same "nothing stays after a different hash" "" "$(loaded)"
  list "${good_a/a.pdf>/TEST-missing.pdf>}" "$good_b"
  same "a file that the server does not have stops the loader" "1 official-samples: a.pdf: cannot load it" "$(run load "$work/out")"
  same "a wrong command is refused" "2" "$(run TEST | cut -c1)"
  same "a load without a folder is refused" "2" "$(run load | cut -c1)"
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
if [[ -z ${SCRIPT:-} ]]; then
  plant "a different hash stops the loader" 's/\$actual != /$actual == TEST \&\& $actual != /'
  plant "nothing stays after a different hash" 's/rm -f "\$file.part"/true/'
  plant "a file that the server does not have stops the loader" 's/if ! curl/if false \&\& ! curl/'
  plant "a row without all columns is refused" 's/|| stop 1 "a row is not complete.*/|| continue/'
  plant "a file without permission in Git is refused" 's/== yes \]\] || stop 1 .*/== yes ]] || true/'
  plant "a file in Git must be in the list" 's/|| stop 1 "\$name is in Git, but.*/|| continue/'
  plant "an empty list is refused" 's/|| stop 2 "the list is empty"/|| true/'
  plant "only https is accepted" 's/\^https:/^https?:/'
  plant "a file name counts once" 's/if listed "\$name"/if false/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
