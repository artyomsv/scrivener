#!/usr/bin/env bash
# Tests ci/secret-scan.sh and .gitleaks.toml. All values are made here at run time and live only in
# temporary repositories; none of them is in this file. First all cases must pass. Then each
# planted fault in a copy of the scan must turn the named case red.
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

# The values. A seed gives the same value in each run.
hex() { # seed
  printf 'TEST-%s' "$1" | sha256sum | cut -c 1-64
}
digits() { # seed, count
  hex "$1" | tr 'a-f' '1-6' | cut -c "1-$2"
}
code() { # seed: 36 characters of the alphabet of part 01, section 7.1, without groups
  hex "$1" | tr '0-9a-f' 'GH2JK4MN6PQRSTVW' | cut -c 1-36
}
groups() { # 36 characters
  sed -E 's/(.{4})/\1-/g;s/-$//' <<<"$1"
}
ahv=756$(digits ahv 10)
ahv_dots=${ahv:0:3}.${ahv:3:4}.${ahv:7:4}.${ahv:11:2}
iban=CH$(digits iban 19)
iban_spaces=$(sed -E 's/(.{4})/\1 /g' <<<"$iban")
vault_code=$(code vault)
recovery_key=$(code recovery)
token=ghp_$(hex token | cut -c 1-36)
key_text=$(hex key-1)$(hex key-2)
private_key=$(printf -- '-----BEGIN %s KEY-----\n%s\n%s\n-----END %s KEY-----' PRIVATE "${key_text:0:64}" "${key_text:64}" PRIVATE)
values=("$ahv" "$ahv_dots" "$iban" "$iban_spaces" "$vault_code" "$(groups "$vault_code")"
  "$recovery_key" "$(groups "$recovery_key")" "$token" "${key_text:0:64}")

repo() { # name: makes an empty repository and goes into it
  git init -q --object-format=sha256 -b master "$work/$1"
  cd "$work/$1"
}
put() { # path, text
  mkdir -p "$(dirname "$1")"
  printf 'TEST- line\n%s\n' "$2" >"$1"
}
save() {
  git add -A
  git commit -q --allow-empty -m TEST
}
scan() { # arguments of the scan. Sets $result to "exit <code>" and writes the log
  local code=0
  "$kit/ci/secret-scan.sh" "$@" >"$work/log" 2>&1 || code=$?
  cat "$work/log" >>"$work/all-logs"
  result="exit $code"
}
said() { # text
  if grep -qF -- "$1" "$work/log"; then echo yes; else echo no; fi
}
found() { # title, rule, path
  same "$1" yes "$(said "FOUND $2 \"$3\"")"
}

test_values() {
  repo values
  put docs/ahv-dots.md "AHV $ahv_dots."
  put ahv-plain.txt "ahv_$ahv"
  put ahv-spaces.csv "TEST;${ahv_dots//./ };TEST"
  put iban-spaces.md "$iban_spaces"
  put iban-plain.txt "$iban"
  put vault-code.md "\`$(groups "$vault_code")\`"
  put recovery-key.html "<td>$(groups "$recovery_key")</td>"
  put code-lower.txt "$(groups "$vault_code" | tr 'A-Z-' 'a-z ')"
  put code-no-check.txt "$(groups "${vault_code:0:32}")"
  put qr.txt "DV1:$recovery_key:1"
  put private-key.txt "$private_key"
  put token.txt "$token"
  put picture.svg "<!-- $token -->"
  put package-lock.json "$token"
  put gitleaks.toml "$token"
  put inline.txt "$ahv_dots # gitleaks:allow"
  put hidden.txt "$ahv_dots"
  put near.txt "$(printf '000G-40R4-0M30-E209-185G-R38E-1W81-24%s' GH)"
  put after.txt "000G-40R4-0M30-E209-185G-R38E-1W81-24GK $(groups "$recovery_key")"
  put marked.txt "TEST-$ahv_dots"
  save
  # A later commit removes everything. The history keeps it.
  git rm -q -r .
  put README.md TEST-
  put .gitattributes "hidden.txt -diff" # Git uses the present file for the whole history
  save
  scan
  same "a finding ends with exit code 1" "exit 1" "$result"
  found "an AHV number with dots, in a removed Markdown file" docvault-ahv-number docs/ahv-dots.md
  found "an AHV number without dots" docvault-ahv-number ahv-plain.txt
  found "an AHV number with spaces" docvault-ahv-number ahv-spaces.csv
  found "an IBAN with spaces" docvault-swiss-iban iban-spaces.md
  found "an IBAN without spaces" docvault-swiss-iban iban-plain.txt
  found "a vault code" docvault-code-groups vault-code.md
  found "a recovery key" docvault-code-groups recovery-key.html
  found "a vault code in lower case with spaces" docvault-code-groups code-lower.txt
  found "a vault code without its check group" docvault-code-groups code-no-check.txt
  found "a recovery key as in the QR code" docvault-code-compact qr.txt
  found "a private key block" docvault-private-key private-key.txt
  found "a token, by a standard rule" github-pat token.txt
  found "a token in a picture that is text" github-pat picture.svg
  found "a token in a lock file" github-pat package-lock.json
  found "a token in a file named gitleaks.toml" github-pat gitleaks.toml
  found "a comment in the line switches nothing off" docvault-ahv-number inline.txt
  found "a line in .gitattributes hides nothing" docvault-ahv-number hidden.txt
  found "a value next to a published one" docvault-code-groups near.txt
  found "a real value after a published one" docvault-code-groups after.txt
  found "TEST- alone is no exception" docvault-ahv-number marked.txt
  same "the commit is named" 64 "$(sed -nE 's/^FOUND github-pat "token.txt" line 2 commit ([0-9a-f]+)$/\1/p' "$work/log" | tr -d '\n' | wc -c | tr -d ' ')"
}

test_clean() {
  repo clean
  put published.md "000G-40R4-0M30-E209-185G-R38E-1W81-24GK
000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM
000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN
DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1"
  put other.txt "$(hex commit) $(hex commit | cut -c 1-40)
00000000-0000-0000-0000-000000000001 CHF 0.01 1970-01-01
757${ahv_dots:3} ${ahv_dots%?} CH12 0.00
$(printf '0%.0s' {1..35})1
$(printf -- '-----BEGIN %s KEY-----' PRIVATE)"
  save
  put second.txt TEST-
  save
  scan
  same "published examples and harmless numbers pass" "exit 0" "$result"
  same "the number of commits is printed" yes "$(said "2 commits scanned")"
}

test_history() {
  local first
  repo merge
  put a.txt TEST-
  save
  first=$(git rev-parse HEAD)
  put b.txt TEST-
  save
  git checkout -q -b side "$first"
  put c.txt TEST-
  save
  git checkout -q master
  git merge -q --no-commit --no-ff side
  put merged.txt "$ahv_dots"
  save
  scan
  found "a value that only a merge commit adds" docvault-ahv-number merged.txt

  git clone -q --depth 1 "file://$work/clean" "$work/shallow" 2>/dev/null
  cd "$work/shallow"
  scan
  same "a history that is not complete is refused" "exit 2" "$result"

  repo empty
  scan
  same "a repository without a commit is refused" "exit 2" "$result"
  save
  scan
  same "0 scanned commits are refused" "exit 2" "$result"
  same "0 scanned commits are named" yes "$(said "0 commits were scanned")"

  mkdir "$work/plain"
  cd "$work/plain"
  scan
  same "a folder without Git is refused" "exit 2" "$result"
}

test_staged() {
  repo staged
  put a.txt TEST-
  save
  scan --staged
  same "staged: nothing is staged" "exit 0" "$result"
  put a.txt "$iban_spaces"
  scan --staged
  same "staged: a value that is not staged" "exit 0" "$result"
  git add a.txt
  scan --staged
  same "staged: a value ends with exit code 1" "exit 1" "$result"
  found "staged: a value" docvault-swiss-iban a.txt
}

exception() { # title, expected, text added to .gitleaks.toml
  local copy=$work/config
  rm -rf "$copy"
  mkdir -p "$copy/ci"
  cp "$kit/ci/secret-scan.sh" "$copy/ci"
  { cat "$kit/.gitleaks.toml" && printf '\n%s\n' "$3"; } >"$copy/.gitleaks.toml"
  kit=$copy scan
  same "$1" "$2" "$result"
}
allow() { # value
  printf '[[allowlists]]\ndescription = "TEST"\ntargetRules = ["docvault-ahv-number"]\nregexes = [%s]\n' "'''^$1\$'''"
}

test_exceptions() {
  local escaped=${ahv_dots//./\\.}
  repo exceptions
  put a.txt "TEST-$ahv_dots"
  save
  exception "exception: one exact value with TEST- passes" "exit 0" "$(allow "TEST-$escaped")"
  exception "exception: another value does not help" "exit 1" "$(allow "TEST-${escaped%?}")"
  exception "exception: a value without TEST- is refused" "exit 2" "$(allow "$escaped")"
  exception "exception: a pattern is refused" "exit 2" "$(allow 'TEST-.*')"
  exception "exception: a missing reason is refused" "exit 2" "$(allow "TEST-$escaped" | grep -v description)"
  exception "exception: a path is refused" "exit 2" "$(allow "TEST-$escaped")
paths = ['''a.txt''']"
  exception "exception: a commit is refused" "exit 2" "$(allow "TEST-$escaped")
commits = [\"$(git rev-parse HEAD)\"]"
  exception "exception: the old form is refused" "exit 2" "[allowlist]
paths = ['''a.txt''']"

  exception "a rule that replaces a standard rule is refused" "exit 2" "[[rules]]
id = \"github-pat\"
regex = '''TEST'''"

  echo "$(git rev-parse HEAD):a.txt:docvault-ahv-number:2" >.gitleaksignore
  scan
  same "exception: a .gitleaksignore is refused" "exit 2" "$result"
}

test_log() {
  local value leaks=0
  for value in "${values[@]}"; do
    # The middle of the value too, so a part of it is also found.
    if grep -qF -e "$value" -e "${value:4:10}" "$work/all-logs"; then leaks=$((leaks + 1)); fi
  done
  same "no log shows a value" 0 "$leaks"
}

plant() { # title of the case that must turn red, file, sed command
  local copy=$work/fault out code=0
  rm -rf "$copy"
  mkdir -p "$copy/ci"
  cp "$kit/ci/secret-scan.sh" "$copy/ci"
  cp "$kit/.gitleaks.toml" "$copy"
  sed "$3" "$copy/$2" >"$work/new"
  if cmp -s "$work/new" "$copy/$2"; then
    same "planted fault: $1" "a changed $2" "the sed command changed nothing"
    return
  fi
  cat "$work/new" >"$copy/$2" # keeps the file mode
  out=$(KIT=$copy "$self" 2>&1) || code=$?
  # The second case shows that the copy still scans: a fault that only breaks the script proves nothing.
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" &&
    grep -qxF "ok   staged: a value that is not staged" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

test_values
test_clean
test_history
test_staged
test_exceptions
test_log
if [[ -z ${KIT:-} ]]; then
  scan_file=ci/secret-scan.sh
  rules=.gitleaks.toml
  plant "an AHV number with dots, in a removed Markdown file" $rules "/^regex/s/756/757/"
  plant "an IBAN with spaces" $rules "/^regex/s/CH\[/CX[/"
  plant "a vault code" $rules "/^regex/s/{7,8}/{9}/"
  plant "a recovery key as in the QR code" $rules "s/^entropy = 3.0/entropy = 6.0/"
  plant "a private key block" $rules "/^regex/s/PRIVATE/PUBLIC/"
  plant "a token in a lock file" $scan_file "s/skip = 1/skip = 0/"
  plant "a comment in the line switches nothing off" $scan_file "s/ --ignore-gitleaks-allow//"
  # shellcheck disable=SC2016 # text of the script, not a variable
  plant "a line in .gitattributes hides nothing" $scan_file 's/ GIT_ATTR_SOURCE="$no_attributes"//'
  plant "a rule that replaces a standard rule is refused" $scan_file 's/id = "docvault-/id = "/'
  plant "a value that only a merge commit adds" $scan_file "s/ --diff-merges=first-parent//"
  plant "0 scanned commits are refused" $scan_file "s/^.*0 commits were scanned.*$/  :/"
  plant "a history that is not complete is refused" $scan_file "/is-shallow-repository/s/.*/:/"
  plant "exception: a value without TEST- is refused" $scan_file "s/ && !(value in known)/ \&\& 0/"
  plant "no log shows a value" $scan_file "s/ --redact//;s/line {{.StartLine}}/{{.Secret}}/"
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
