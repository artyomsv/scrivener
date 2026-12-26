#!/usr/bin/env bash
# Checks the list of official samples and loads the files (part 10, section 3).
#
#   ci/official-samples.sh check           the list is complete, and Git holds no file without permission
#   ci/official-samples.sh load <folder> [<base>]
#                                          the same check, then load each file and compare its SHA-256
#
# With a base commit (a pull request) it loads only the rows that are new or different from the list of
# the base, and prints the others. It loads all rows when it cannot compare: the base is empty or not in
# this repository, or this script, its workflow or the columns of the list changed.
# A server without an answer is only a warning when the row of its file is the same as in the base. For a new
# or changed row, and without a base, it is a fault. When no server at all gives an answer, the run is red.
#
# The list is the table in testdata/official/SOURCES.md. The folder must be outside the repository
# or ignored by Git. Exit code 1: a rule is broken, a load failed or a hash is different.
# Exit code 2: wrong use, or there is no list. A fault in the list stops the script at once. A file
# with a fault does not hide the other files: each one is loaded and named.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
place=testdata/official
list=$root/$place/SOURCES.md
# A change of these can change the result of each row.
rules=(ci/official-samples.sh .github/workflows/official-samples.yml)
max_bytes=20000000

stop() { # exit code, text
  echo "official-samples: $2" >&2
  exit "$1"
}

rows=()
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
    rows+=("$line") names+=("$name") in_git+=("$git") hashes+=("$hash") addresses+=("$address")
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

# Prints why all rows are loaded, or nothing. The list of the base goes into the file.
why_all() { # base, file
  local rule
  if [[ -z $1 ]]; then
    echo "there is no base to compare with"
  elif [[ ! $1 =~ ^[0-9a-f]{40,64}$ ]] || ! git -C "$root" cat-file -e "$1^{commit}" 2>/dev/null; then
    echo "the base is not in this repository"
  elif ! git -C "$root" show "$1:$place/SOURCES.md" >"$2" 2>/dev/null; then
    echo "the base has no list"
  elif [[ $(grep '^| File |' "$2") != "$(grep '^| File |' "$list")" ]]; then
    echo "the columns of the list changed"
  else
    for rule in "${rules[@]}"; do
      if ! git -C "$root" diff --quiet "$1" -- "$rule"; then
        echo "$rule changed"
        return
      fi
    done
  fi
}

# Exit code 3: the server gave no answer. 1: each other fault.
load_one() { # number in the list, folder
  local name=${names[$1]} file=$2/${names[$1]} actual code=0
  rm -f "$file"
  curl --fail --silent --show-error --location --proto =https --proto-redir =https --retry 2 \
    --connect-timeout 20 --max-time 120 --max-filesize "$max_bytes" --output "$file.part" "${addresses[$1]}" || code=$?
  if [[ $code -ne 0 ]]; then
    rm -f "$file.part"
    case $code in
      # No name, no connection, no time left, or an empty or broken answer
      5 | 6 | 7 | 28 | 35 | 52 | 56)
        echo "$name: no answer from the server (curl $code), so the hash was not compared"
        return 3
        ;;
      22) echo "$name: the server answers, but does not give the file" ;;
      *) echo "$name: cannot load it (curl $code)" ;;
    esac
    return 1
  fi
  actual=$(sha256sum <"$file.part")
  actual=${actual%% *}
  if [[ $actual != "${hashes[$1]}" ]]; then
    rm -f "$file.part"
    echo "$name: different SHA-256, expected ${hashes[$1]}, actual $actual"
    return 1
  fi
  mv "$file.part" "$file"
}

load() { # folder, base
  local i why old fault code loaded=0 silent=0 faults=0
  mkdir -p "$1"
  old=$(mktemp)
  why=$(why_all "$2" "$old")
  if [[ -n $why ]]; then echo "all rows are loaded: $why"; fi
  for i in "${!names[@]}"; do
    if [[ -z $why ]] && grep -qxF -- "${rows[i]}" "$old"; then
      echo "not loaded: ${names[i]}, its row is the same as in the base"
      continue
    fi
    loaded=$((loaded + 1))
    if fault=$(load_one "$i" "$1"); then
      echo "ok   ${names[i]}"
    else
      code=$?
      if [[ $code -eq 3 ]] && grep -qxF -- "${rows[i]}" "$old"; then
        silent=$((silent + 1))
        echo "::warning title=Official samples::$fault"
        echo "- Warning: $fault. Its row did not change." >>"${GITHUB_STEP_SUMMARY:-/dev/null}"
        continue
      fi
      echo "official-samples: $fault" >&2
      faults=$((faults + 1))
    fi
  done
  rm -f "$old"
  [[ $faults -eq 0 ]] || stop 1 "$faults of $loaded files have a fault"
  # Then the fault can be in this script or on this machine, and nothing was compared.
  [[ $silent -eq 0 || $silent -lt $loaded ]] || stop 1 "no server gave an answer"
  loaded=$((loaded - silent))
  echo "ok   $loaded files loaded, $((${#names[@]} - loaded)) not loaded"
}

case "${1:-}/$#" in
  check/1 | load/2 | load/3) ;;
  *) stop 2 "usage: $0 check | load <folder> [<base>]" ;;
esac
read_list
check_git
echo "ok   ${#names[@]} files in the list, $total key amounts"
if [[ $1 == load ]]; then load "$2" "${3:-}"; fi
