#!/usr/bin/env bash
# Checks all workflows and own actions with actionlint, zizmor and our rules (part 09, section 5.1). It also
# looks in all scripts for a login to a registry.
# The rules about gates, rights and groups are in the module arch (T-ARC-27).
#
# An exception for zizmor is a comment with its reason: "# zizmor: ignore[<audit>] <reason>".
# Exit code 0: nothing found. 1: a finding. 2: the check did not run.
# shellcheck disable=SC2329 # "check" calls the functions.
set -euo pipefail
cd "$(dirname "$0")/.."

fail() {
  echo "workflow-lint: $1" >&2
  exit 2
}

actionlint=$(ci/load-tool.sh actionlint) || fail "no actionlint"
shellcheck=$(ci/load-tool.sh shellcheck) || fail "no shellcheck"
zizmor=$(ci/load-tool.sh zizmor) || fail "no zizmor"
yq=$(ci/load-tool.sh yq) || fail "no yq"
list=$(git ls-files -- ':(glob).github/workflows/*.yml' ':(glob).github/workflows/*.yaml')
[[ -n $list ]] || fail "there is no workflow"
mapfile -t workflows <<<"$list"
files=("${workflows[@]}")
list=$(git ls-files -- ':(glob)**/action.yml' ':(glob)**/action.yaml')
if [[ -n $list ]]; then
  mapfile -t actions <<<"$list"
  files+=("${actions[@]}")
fi
red=0

check() { # title, command...
  local title=$1
  shift
  if "$@"; then
    echo "ok   $title"
  else
    echo "RED  $title"
    red=1
  fi
}

# Rules about comments. A parser does not keep them.
comment_rules() { # file
  sed -nE '/^[^#]*uses:.*@[0-9a-f]{40}/{/ # v[0-9][0-9.]*( |$)/!s/^ */action has no version in a comment: /p}' "$1"
  sed -nE '/# *zizmor: *ignore\[[^]]*\] *$/s/^ */exception has no reason: /p' "$1"
}

own_rules() {
  local file found line count=0
  for file in "${files[@]}"; do
    # "explode" writes the content of each YAML anchor to its place.
    if ! found=$("$yq" --output-format json 'explode(.)' "$file" | jq --raw-output --from-file ci/workflow-rules.jq); then
      found="this file cannot be read"
    fi
    found+=$'\n'$(comment_rules "$file")
    while IFS= read -r line; do
      [[ -n $line ]] || continue
      echo "$file: $line"
      count=$((count + 1))
    done <<<"$found"
  done
  [[ $count -eq 0 ]]
}

# Such a file could switch off a rule for a whole workflow, and nobody sees it there.
no_settings_files() {
  local found
  found=$(git ls-files -- '.github/actionlint.y*ml' '.github/zizmor.y*ml' 'zizmor.y*ml')
  [[ -z $found ]] || {
    echo "not permitted, write an exception beside its line: $found"
    return 1
  }
}

# Only these files may log in to a registry. A file without a login must leave the list.
login_files=(ci/first-push.sh)

# Prints "<file>:<line>" for each login, and never the text: it can hold a password. A command can go over
# more lines. The word in brackets keeps this file out of its own search.
find_logins() { # file...
  LC_ALL=C awk '
    BEGIN {
      program = "(docker|podman|nerdctl|buildah|skopeo|oras|crane|gcrane|krane|regctl|cosign|helm|trivy|flux)"
      command = "(^|[^a-z0-9_-])" program "[\"\047}]*([ \t,[]+[^;|& \t]+)*[ \t,[\"\047]+login([^a-z0-9_.=:/-]|$)"
      other = "login-actio[n]|docker_auth_confi[g]|registry_auth_fil[e]|\"auth[s]\"|--(src-|dest-)?cred[s]([^a-z]|$)"
    }
    FNR == 1 { text = "" }
    /^[ \t]*#/ { next }
    {
      text = text tolower($0)
      if (sub(/\\\r?$/, " ", text)) next
      if (text ~ command || text ~ other) print FILENAME ":" FNR
      text = ""
    }' "$@"
}

no_registry_login() {
  local list file found red=0
  list=$(git grep -lIiE 'login|auth|creds' -- . ':!*.md' ':!docs/' ':!design/') || fail "cannot search for logins"
  mapfile -t list <<<"$list"
  found=$(find_logins "${list[@]}") || fail "cannot search for logins"
  for file in "${login_files[@]}"; do
    if ! grep -qF "$file:" <<<"$found"; then
      echo "$file: has no login to a registry, take it out of the list in ci/workflow-lint.sh"
      red=1
    fi
    found=$(grep -vF "$file:" <<<"$found" || true)
  done
  if [[ -n $found ]]; then
    while read -r file; do echo "$file: login to a registry is not permitted here"; done <<<"$found"
    red=1
  fi
  [[ $red -eq 0 ]]
}

check "own rules" own_rules
check "no login to a registry" no_registry_login
check "no settings file of a tool" no_settings_files
# actionlint does not know "$/", the form of July 2026 for an action of the same repository.
own_action='specifying action "\$/\.github/actions/[a-z-]+" in invalid format because ref is missing'
# It also does not know "queue", which release.yml needs (part 11, section 4). GitHub accepts it.
queue='unexpected key "queue" for "concurrency" section'
check "actionlint" "$actionlint" -no-color -shellcheck "$shellcheck" -pyflakes "" -ignore "$own_action" \
  -ignore "$queue" "${workflows[@]}"
# --offline: the result depends only on the files. The folder also holds dependabot.yml.
check "zizmor" "$zizmor" --offline --no-config --no-progress --color never --strict-collection .
echo "workflow-lint: ${#files[@]} files checked"
exit "$red"
