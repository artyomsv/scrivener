#!/usr/bin/env bash
# Tests ci/file-guard.sh and ci/hooks/pre-commit in temporary repositories. All planted files and
# values are made here at run time. First all cases must pass. Then each planted fault in a copy of
# the scripts must turn the named case red.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
kit=${KIT:-$(dirname "$(dirname "$self")")} # the folder with ci/ and .gitleaks.toml
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cases=0
red=0

export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=TEST GIT_AUTHOR_EMAIL=TEST@invalid GIT_COMMITTER_NAME=TEST GIT_COMMITTER_EMAIL=TEST@invalid

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}
repo() { # name: makes an empty repository and goes into it
  git init -q --object-format=sha256 -b master "$work/$1"
  cd "$work/$1"
}
put() { # path, content for printf
  mkdir -p "$(dirname "$1")"
  # shellcheck disable=SC2059 # the content holds bytes like \377
  printf "$2" >"$1"
}
guard() { # arguments of the guard. Sets $result to "exit <code>" and writes the log
  local code=0
  "$kit/ci/file-guard.sh" "$@" >"$work/log" 2>&1 || code=$?
  result="exit $code"
}
lines() { # path as it is printed
  grep -cF "REFUSED $1: " "$work/log" || true
}

pdf='%%PDF-1.7 TEST'
# shellcheck disable=SC2034 # test_types reads them by their name.
jpeg='\377\330\377\340TEST' png='\211PNG\r\n\032\nTEST' heic='\0\0\0\030ftypheicTEST'
xml='<TEST/>'

test_types() {
  local path
  local refused=(docs/a.pdf docs/a.jpg docs/a.jpeg docs/a.png docs/a.heic docs/a.xml docs/a.docx
    docs/A.PDF ui/design/a.jpg design/a.pdf design/a.xml gradle/a.xml testdata.pdf my-testdata/a.pdf)
  local passed=(testdata/made/TEST-a.pdf testdata/formats/TEST-a.xml testdata/official/TEST-a.png
    design/reference/pages/a.jpg design/brand/a.png gradle/verification-metadata.xml docs/a.md docs/a.svg)
  local renamed=(pdf jpeg png heic)

  repo types
  for path in "${refused[@]}" "${passed[@]}"; do put "$path" TEST; done
  for path in "${renamed[@]}"; do put "docs/$path.txt" "${!path}"; done
  put testdata/made/TEST-b.pdf "$pdf"
  put design/b.pdf.jpg "$pdf"
  put "docs/ä b.xml" "$xml"
  put docs/note.txt "a text about %%PDF-"
  git add -A
  git commit -q -m TEST
  guard
  same "refused files end with exit code 1" "exit 1" "$result"
  for path in "${refused[@]}"; do same "refused: $path" 1 "$(lines "$path")"; done
  for path in "${renamed[@]}"; do same "refused by its content: $path" 1 "$(lines "docs/$path.txt")"; done
  same "a PDF with the name of a picture is refused" 1 "$(lines design/b.pdf.jpg)"
  same "one line for each refused file" 20 "$(grep -c '^REFUSED' "$work/log")"

  git rm -q -r --cached .
  git add testdata design/reference design/brand gradle/verification-metadata.xml docs/a.md docs/a.svg docs/note.txt
  git commit -q -m TEST
  guard
  same "the same files in their permitted places pass" "exit 0" "$result"
  same "the number of files is printed" 1 "$(grep -c '10 files checked, 0 findings' "$work/log")"
}

test_made_files() {
  local made file
  made=$(dirname "$(dirname "$self")")/testdata/made
  repo made
  mkdir -p testdata docs
  cp -R "$made" testdata/made
  git add -A
  git commit -q -m TEST
  guard
  same "the made files pass in testdata" "exit 0" "$result"
  cp -R "$made" docs/made
  git add -A
  git commit -q -m TEST
  guard
  same "the made files are refused in another folder" "exit 1" "$result"
  for file in docs/made/*; do same "refused: $file" 1 "$(lines "$file")"; done
}

test_size() {
  repo size
  mkdir -p testdata/made
  head -c 5000000 /dev/zero >limit.bin
  git add -A
  git commit -q -m TEST
  guard
  same "a file of 5 MB passes" "exit 0" "$result"
  head -c 5000001 /dev/zero >over.bin
  cp over.bin testdata/made/TEST-over.pdf
  git add -A
  git commit -q -m TEST
  guard
  same "a file of 5 MB + 1 byte ends with exit code 1" "exit 1" "$result"
  same "a file of 5 MB + 1 byte is refused" 1 "$(lines over.bin)"
  same "the size also counts in testdata" 1 "$(lines testdata/made/TEST-over.pdf)"
}

test_staged() {
  repo staged
  guard
  same "a repository without a commit is refused" "exit 2" "$result"
  put docs/a.md TEST
  git add -A
  guard --staged
  same "staged: a text passes in the first commit" "exit 0" "$result"
  git commit -q -m TEST
  put docs/a.pdf "$pdf"
  guard --staged
  same "staged: a file that is not staged" "exit 0" "$result"
  git add -A
  rm docs/a.pdf
  guard --staged
  same "staged: a PDF, also when the folder does not hold it any more" "exit 1" "$result"
  git commit -q -m TEST
  git rm -q --cached docs/a.pdf
  guard --staged
  same "staged: a PDF may be removed" "exit 0" "$result"
}

commit() { # title, expected
  local code=0 before after
  before=$(git rev-parse HEAD)
  git commit -q -m TEST >"$work/log" 2>&1 || code=$?
  after=$(git rev-parse HEAD)
  if [[ $code -eq 0 && $before != "$after" ]]; then code="made"; else code="stopped"; fi
  same "$1" "$2" "$code"
}

test_hook() {
  local number
  number=$(printf '756.%s' "$(printf TEST- | sha256sum | tr 'a-f' '1-6' | sed -E 's/^(.{4})(.{4})(.{2}).*/\1.\2.\3/')")
  repo hook
  git commit -q --allow-empty -m TEST
  git config core.hooksPath "$kit/ci/hooks"

  put a.txt "$number"
  git add -A
  commit "hook: a commit with a planted secret" stopped
  same "hook: the secret is the reason" 1 "$(grep -c '^FOUND docvault-ahv-number "a.txt"' "$work/log")"
  same "hook: the value is not printed" 0 "$(grep -cF "$number" "$work/log")"
  put docs/a.pdf "$pdf"
  git add -A
  commit "hook: a commit with both faults" stopped
  same "hook: the first fault does not hide the second" 1 "$(lines docs/a.pdf)"
  git rm -q -f a.txt
  commit "hook: a commit with a PDF" stopped
  git rm -q -f docs/a.pdf
  put a.txt TEST-
  git add -A
  commit "hook: a clean commit" made
}

plant() { # title of the case that must turn red, file, sed command
  local copy=$work/fault out code=0
  rm -rf "$copy"
  mkdir -p "$copy/ci/hooks"
  cp "$kit/ci/secret-scan.sh" "$kit/ci/file-guard.sh" "$copy/ci"
  cp "$kit/ci/hooks/pre-commit" "$copy/ci/hooks"
  cp "$kit/.gitleaks.toml" "$copy"
  sed "$3" "$copy/$2" >"$work/new"
  if cmp -s "$work/new" "$copy/$2"; then
    same "planted fault: $1" "a changed $2" "the sed command changed nothing"
    return
  fi
  cat "$work/new" >"$copy/$2" # keeps the file mode
  out=$(KIT=$copy "$self" 2>&1) || code=$?
  # The second case shows that the copy still works: a fault that only breaks the script proves nothing.
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" &&
    grep -qxF "ok   the same files in their permitted places pass" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

test_types
test_made_files
test_size
test_staged
test_hook
if [[ -z ${KIT:-} ]]; then
  guard_file=ci/file-guard.sh
  hook=ci/hooks/pre-commit
  plant "refused: docs/a.heic" $guard_file 's/ | \*\.heic / /'
  plant "refused: docs/A.PDF" $guard_file 's/shopt -s nocasematch/:/'
  plant "refused: design/a.pdf" $guard_file 's/"picture design/*" design/'
  plant "refused by its content: jpeg" $guard_file 's/ffd8ff\*/TEST/'
  plant "a file of 5 MB + 1 byte is refused" $guard_file 's/^max_bytes=5000000/max_bytes=5000001/'
  plant "a file of 5 MB passes" $guard_file 's/^max_bytes=5000000/max_bytes=4999999/'
  plant "hook: a commit with a planted secret" $hook 's/^.*secret-scan.sh.*$/:/'
  plant "hook: a commit with a PDF" $hook 's/^.*file-guard.sh.*$/:/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
