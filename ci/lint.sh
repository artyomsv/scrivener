#!/usr/bin/env bash
# Looks for faults in shell scripts and Dockerfiles. Exit code 1: there is one.
# Each check runs, also after a red one. The compiler looks at Java, see docvault.java-base.
set -euo pipefail
cd "$(dirname "$0")/.."

shellcheck=$(ci/load-tool.sh shellcheck)
hadolint=$(ci/load-tool.sh hadolint)
list=$(ci/list-files.sh shell)
mapfile -t shell_files <<<"$list"
list=$(ci/list-files.sh docker)
mapfile -t docker_files <<<"$list"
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

check "shell scripts" "$shellcheck" "${shell_files[@]}"
if [[ -n $list ]]; then
  check "Dockerfiles" "$hadolint" "${docker_files[@]}"
else
  echo "ok   there is no Dockerfile"
fi
exit "$red"
