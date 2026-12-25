#!/usr/bin/env bash
# Compares the settings on GitHub with part 11, section 5 and prints each one that is weaker, with
# its place on GitHub. The wanted settings are in ci/repo-settings.expected.
#
#   ci/repo-settings-check.sh A   direct commits to master
#   ci/repo-settings-check.sh B   pull requests with required checks
#
# Only the owner runs it, on the own machine with the own login of gh: reading the settings needs a
# strong token, and such a token never goes into a workflow. It only reads. Needs gh, jq and bash.
# Exit code 0: all as wanted. 1: a setting is weaker. 2: a setting could not be read.
# shellcheck disable=SC2016 # The programs for jq hold the names of variables.
set -euo pipefail

repository=artyomsv/scrivener
gh_minimum=2.107.0 # part 11, section 13
here=$(cd "$(dirname "$0")" && pwd)
workflows=$here/../.github/workflows
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
unset GH_DEBUG # it would print the requests

fail() {
  echo "repo-settings: $1" >&2
  exit 2
}

# jq for Windows ends its lines with CR and LF.
json() {
  jq "$@" | tr -d '\r'
}

check_gh() {
  local version
  command -v jq >/dev/null || fail "jq is missing"
  version=$(gh --version | sed -nE '1s/^gh version ([0-9]+\.[0-9]+\.[0-9]+).*/\1/p') || fail "gh is missing"
  [[ -n $version && $(printf '%s\n' "$gh_minimum" "$version" | sort -V | head -n 1) == "$gh_minimum" ]] ||
    fail "gh is ${version:-unknown}, but $gh_minimum or newer is needed"
}

# The only call to GitHub. The text of an error stays in the file; only its number is printed.
get() { # path, file for the answer
  if ! gh api --hostname github.com --method GET "$1" >"$2" 2>"$work/error"; then
    grep -oE 'HTTP [0-9]{3}' "$work/error" | head -n 1 >"$2.reason" || true
    return 1
  fi
}

get_rulesets() { # file
  local id
  get "repos/$repository/rulesets?includes_parents=true&per_page=100" "$1.list" || return 1
  json --raw-output '.[].id' "$1.list" >"$work/ids" || return 1
  : >"$work/rulesets"
  while read -r id; do
    get "repos/$repository/rulesets/$id" "$work/ruleset" || return 1
    cat "$work/ruleset" >>"$work/rulesets"
  done <"$work/ids"
  json --slurp . "$work/rulesets" >"$1"
}

get_environments() { # file
  local name
  get "repos/$repository/environments?per_page=100" "$1.list" || return 1
  json --raw-output '.environments[] | select(.deployment_branch_policy.custom_branch_policies == true) | .name | @uri' \
    "$1.list" >"$work/names" || return 1
  : >"$work/places"
  while read -r name; do
    get "repos/$repository/environments/$name/deployment-branch-policies?per_page=100" "$work/answer" || return 1
    json --arg name "$name" '{($name): .branch_policies}' "$work/answer" >>"$work/places" || return 1
  done <"$work/names"
  json --slurpfile places "$work/places" \
    '($places | add) as $places | .environments[] |= . + {places: $places[.name | @uri]}' "$1.list" >"$1"
}

# Loads each document once. A document that GitHub refuses has no file.
document() { # name. Sets $answer
  answer=$work/$(tr -c 'a-z\n' _ <<<"$1").json
  [[ ! -e $answer.asked ]] || return 0
  : >"$answer.asked"
  case $1 in
    repository) get "repos/$repository" "$answer" || rm -f "$answer" ;;
    rulesets) get_rulesets "$answer" || rm -f "$answer" ;;
    environments) get_environments "$answer" || rm -f "$answer" ;;
    *) get "repos/$repository/$1" "$answer" || rm -f "$answer" ;;
  esac
}

# Prints the name of the gate of a workflow that runs on pull requests: the job "gate", or the only
# job. "(paths)" means: it starts only for some paths (part 11, section 4.11). A required check that does
# not start blocks each other pull request. Reads the layout that Prettier writes, see ci/format.sh.
gate_of() { # workflow file
  awk '
    { sub(/\r$/, ""); sub(/(^|[ \t])#.*/, "") }
    /^[^ ]/ { part = $1; gsub(/[:"\047]/, "", part) }
    part == "on" && /^  [^ ]/ { event = $1; gsub(/[:"\047]/, "", event) }
    part == "on" {
      if (event == "pull_request" && $0 ~ /[ {,"\047]paths(-ignore)?["\047]?:/) filtered = 1
      gsub(/[^A-Za-z_]+/, " ")
      if ((" " $0 " ") ~ / pull_request /) runs = 1
      next
    }
    part != "jobs" { next }
    /^  [^ ]/ { job = $1; gsub(/[:"\047]/, "", job); jobs++; name[job] = job; next }
    /^    name:/ { sub(/^ *name: */, ""); gsub(/["\047]| *$/, ""); name[job] = $0 }
    END {
      if (!runs) exit
      if (filtered) print "(paths)"
      else if ("gate" in name) print name["gate"]
      else if (jobs == 1) print name[job]
      else print "-"
    }
  ' "$1"
}

red=0
unread=0
row() { # setting, place, document, what is read, wanted value
  local value
  document "$3"
  if [[ ! -f $answer ]] || ! value=$(json --compact-output --arg check "$check" --arg owner "${repository%/*}" \
    --argjson files "$files" "$functions $4" "$answer" 2>"$work/error") || [[ -z $value || $value == null ]]; then
    unread=$((unread + 1))
    echo "FAULT  $1: cannot be read$(sed 's/^/, /' "$answer"*.reason 2>/dev/null | head -n 1). Place: $2"
    return
  fi
  if [[ $value == "$5" ]]; then
    echo "ok     $1"
  elif [[ $value == '"later"' ]]; then
    echo "later  $1: no workflow needs it yet"
  else
    red=$((red + 1))
    echo "WEAKER $1: it is $value, wanted is $5. Place: $2"
  fi
}

trim() { # name of a variable
  local -n text=$1
  text=${text#"${text%%[! ]*}"}
  text=${text%"${text##*[! ]}"}
}

mode=${1:-}
[[ $# -eq 1 && ($mode == A || $mode == B) ]] || fail "usage: $0 A|B"
check_gh
functions=$(<"$here/repo-settings.jq")

checks=()
names=()
for file in "$workflows"/*.yml "$workflows"/*.yaml; do
  [[ -f $file ]] || continue
  names+=("${file##*/}")
  gate=$(gate_of "$file")
  if [[ $gate == "(paths)" ]]; then
    [[ $mode == A ]] ||
      echo "skip   ${file##*/}: it starts on a pull request only for some paths, so its check must not be required"
  elif [[ $gate == - && $mode == B ]]; then
    red=$((red + 1))
    echo "WEAKER ${file##*/}: it has several jobs and no job \"gate\", so no check can be required"
  elif [[ -n $gate && $gate != - ]]; then
    checks+=("$gate")
  fi
done
[[ ${#checks[@]} -gt 0 ]] || fail "no workflow runs on pull requests"
files=$(json --null-input --compact-output '$ARGS.positional' --args "${names[@]}")

rows=0
while IFS='|' read -r modes setting place source reads wanted; do
  [[ -n $modes && $modes != "#"* ]] || continue
  [[ -n $wanted ]] || fail "a row is not complete: $setting"
  [[ $modes == *"$mode"* ]] || continue
  rows=$((rows + 1))
  trim setting && trim place && trim source && trim wanted
  list=("")
  [[ $setting != *"\$check"* ]] || list=("${checks[@]}")
  for check in "${list[@]}"; do
    row "${setting/\$check/$check}" "$place" "$source" "$reads" "$wanted"
  done
done <"$here/repo-settings.expected"
[[ $rows -gt 0 ]] || fail "no setting was compared"

echo "repo-settings: mode $mode, $red weaker, $unread not read"
[[ $unread -eq 0 ]] || exit 2
[[ $red -eq 0 ]]
