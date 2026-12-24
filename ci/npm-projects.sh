#!/usr/bin/env bash
# Installs the npm projects and runs their scripts typecheck, lint, test and build.
#
#   ci/npm-projects.sh             each project that exists
#   ci/npm-projects.sh <name>...   only these
#
# Exit code 1: a check is red. Each check runs, also after a red one.
# No install script of a package runs, except those in ci/npm-install-scripts.allowed.
set -euo pipefail
cd "$(dirname "$0")/.."

table=$PWD/ci/npm-install-scripts.allowed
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

# shellcheck disable=SC2329 # The function check calls it.
install_packages() { npm ci --ignore-scripts --no-audit --no-fund; }

# Runs in the folder of the project.
# shellcheck disable=SC2329 # The function check calls it.
install_scripts() { # project
  local project name reason allowed=" " skipped
  while read -r project name reason; do
    [[ $project == "$1" ]] || continue
    if [[ -z $reason ]]; then
      echo "npm-projects: the row of $name has no reason"
      return 1
    fi
    if [[ ! -d node_modules/$name ]]; then
      echo "npm-projects: $name is not installed, so its row in ${table##*/} must go"
      return 1
    fi
    # Without its own input the script could read the next rows of the table.
    npm rebuild --foreground-scripts "$name" </dev/null || return 1
    allowed+="$name "
  done <"$table"

  skipped=$(jq -r '.packages | to_entries[] | select(.value.hasInstallScript)
    | .key | sub("^.*node_modules/"; "")' package-lock.json) || return 1
  for name in $skipped; do
    [[ $allowed == *" $name "* ]] || echo "The install script of $name did not run"
  done
}

projects=("$@")
if [[ $# -eq 0 ]]; then
  for name in ui e2e; do
    [[ ! -f $name/package.json ]] || projects+=("$name")
  done
fi
if [[ ${#projects[@]} -eq 0 ]]; then
  echo "npm-projects: there is no project" >&2
  exit 1
fi

for project in "${projects[@]}"; do
  pushd "$project" >/dev/null
  check "$project: install" install_packages
  check "$project: install scripts" install_scripts "$project"
  for script in typecheck lint test build; do
    check "$project: $script" npm run "$script"
  done
  popd >/dev/null
done
exit "$red"
