#!/usr/bin/env bash
# Checks the list of official samples and loads the files (part 10, section 3).
#
#   ci/official-samples.sh check           the list is complete, and Git holds no file without permission
#   ci/official-samples.sh load <folder>   the same check, then load each file and compare its SHA-256
#
# The list is the table in testdata/official/SOURCES.md. The folder must be outside the repository
# or ignored by Git. Exit code 1: a rule is broken, a load failed or a hash is different.
# Exit code 2: wrong use, or there is no list. The script stops at the first fault.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
place=testdata/official
list=$root/$place/SOURCES.md
max_bytes=20000000

stop() { # exit code, text
  echo "official-samples: $2" >&2
  exit "$1"
}

names=()
in_git=()
hashes=()
addresses=()
total=0

listed() { # name; prints its number in the list
  local i
  for i in "${!names[@]}"; do
    if [[ ${names[i]} == "$1" ]]; then
      echo "$i"
      return 0
    fi
  done
  return 1
}

# A row of the list starts with "| `". Each such row must be complete, so none is skipped in silence.
read_list() {
  local line rest name amounts date git hash address
  # shellcheck disable=SC2016 # The backticks are Markdown, not a command.
  local row='^\| `([^`]*)` \| ([^|]*) \| ([^|]*) \| ([^|]*) \| `([^`]*)` \| <([^>]*)> \|$'
  [[ -f $list ]] || stop 2 "there is no $place/SOURCES.md"
  while IFS= read -r line; do
    [[ $line == '| `'* ]] || continue
    rest=${line:0:60}
    [[ $line =~ $row ]] || stop 1 "a row is not complete: $rest"
    name=${BASH_REMATCH[1]} amounts=${BASH_REMATCH[2]} date=${BASH_REMATCH[3]}
    git=${BASH_REMATCH[4]} hash=${BASH_REMATCH[5]} address=${BASH_REMATCH[6]}
    [[ $name =~ ^[a-z0-9][a-z0-9.-]*$ ]] || stop 1 "bad file name: $rest"
    [[ $amounts =~ ^(0|[1-9][0-9]{0,3})$ ]] || stop 1 "$name: no number of key amounts"
    [[ $date =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]] || stop 1 "$name: no date"
    [[ $git == yes || $git == no ]] || stop 1 "$name: \"In Git\" is not yes or no"
    [[ $hash =~ ^[0-9a-f]{64}$ ]] || stop 1 "$name: no SHA-256"
    [[ $address =~ ^https://[^[:space:]]+$ ]] || stop 1 "$name: no https address"
    if listed "$name" >/dev/null; then stop 1 "$name: twice in the list"; fi
    names+=("$name") in_git+=("$git") hashes+=("$hash") addresses+=("$address")
    total=$((total + amounts))
  done <"$list"
  [[ ${#names[@]} -gt 0 ]] || stop 2 "the list is empty"
}

check_git() {
  local files path name number
  files=$(git -C "$root" -c core.quotePath=false ls-files -- "$place") || stop 2 "cannot read the files in Git"
  while IFS= read -r path; do
    name=${path#"$place/"}
    [[ -n $name && $name != SOURCES.md ]] || continue
    number=$(listed "$name") || stop 1 "$name is in Git, but not in the list"
    [[ ${in_git[number]} == yes ]] || stop 1 "$name is in Git without a permission"
  done <<<"$files"
}

load() { # folder
  local i file actual
  mkdir -p "$1"
  for i in "${!names[@]}"; do
    file=$1/${names[i]}
    rm -f "$file"
    if ! curl --fail --silent --show-error --location --proto =https --proto-redir =https \
      --retry 2 --max-time 120 --max-filesize "$max_bytes" --output "$file.part" "${addresses[i]}"; then
      rm -f "$file.part"
      stop 1 "${names[i]}: cannot load it"
    fi
    actual=$(sha256sum <"$file.part")
    actual=${actual%% *}
    if [[ $actual != "${hashes[i]}" ]]; then
      rm -f "$file.part"
      stop 1 "${names[i]}: different SHA-256, expected ${hashes[i]}, actual $actual"
    fi
    mv "$file.part" "$file"
    echo "ok   ${names[i]}"
  done
}

case "${1:-}/$#" in
  check/1 | load/2) ;;
  *) stop 2 "usage: $0 check | load <folder>" ;;
esac
read_list
check_git
echo "ok   ${#names[@]} files in the list, $total key amounts"
if [[ $1 == load ]]; then load "$2"; fi
