#!/usr/bin/env bash
# Checks the format of the files in Git and changes nothing. Exit code 1: a file has a wrong format.
# Each check runs, also after a red one.
set -euo pipefail
cd "$(dirname "$0")/.."

shfmt=$(ci/load-tool.sh shfmt)
prettier=$(ci/load-tool.sh prettier)
list=$(ci/list-files.sh shell)
mapfile -t shell_files <<<"$list"
list=$(ci/list-files.sh data)
mapfile -t data_files <<<"$list"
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

check "format of Java" ./gradlew spotlessCheck --console=plain
check "format of shell scripts" "$shfmt" --indent 2 --case-indent --diff "${shell_files[@]}"
check "format of data, style and script files" node "$prettier" --check "${data_files[@]}"
exit "$red"
