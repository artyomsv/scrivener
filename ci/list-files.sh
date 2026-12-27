#!/usr/bin/env bash
# Prints the files in Git that a tool for format or lint reads, one path per line.
#
#   ci/list-files.sh shell   scripts, by their ending or by their first line
#   ci/list-files.sh data    files for Prettier
#   ci/list-files.sh docker  Dockerfiles. There can be none
set -euo pipefail
cd "$(dirname "$0")/.."

shell_line='^#!.*[/ ](ba|da)?sh( |$)'

shell_files() {
  local files file first
  # gradlew comes from Gradle, ci/wrapper-check.sh protects its jar.
  files=$(git ls-files -- ':!gradlew' ':!design/')
  while IFS= read -r file; do
    first=""
    if [[ $file != *.sh ]]; then
      [[ -f $file && ${file##*/} != *.* ]] || continue
      IFS= read -r first <"$file" || true
      [[ $first =~ $shell_line ]] || continue
    fi
    echo "$file"
  done <<<"$files"
}

case "${1:-}" in
  shell) files=$(shell_files) ;;
  data)
    # design/ is a reference that nobody changes for its format. ui and Keycloak have a copy of its tokens.css.
    # npm writes package-lock.json, tools/changelog releases.json, and Gradle openapi.json.
    # "npm run api-types" writes generated.ts.
    # The templates of the chart are no YAML before Helm reads them, and its schemas are foreign files.
    # ci/calico.yaml is foreign too, and its hash is in ci/tools.lock.
    files=$(git ls-files -- '*.yml' '*.yaml' '*.json' '*.css' '*.ts' '*.tsx' '*.mts' '*.js' '*.mjs' \
      ':!design/' ':!ui/src/design/tokens.css' \
      ':!deploy/keycloak/theme/docvault/login/resources/css/tokens.css' ':!:(glob)**/package-lock.json' \
      ':!releases.json' ':!ui/src/api/openapi.json' ':!ui/src/api/generated.ts' \
      ':!deploy/helm/docvault/templates/' ':!deploy/helm/schemas/' ':!ci/calico.yaml')
    ;;
  docker)
    files=$(git ls-files -- ':(glob)**/Dockerfile' ':(glob)**/Dockerfile.*' '*.Dockerfile' \
      ':!*.dockerignore')
    ;;
  *)
    echo "usage: $0 shell|data|docker" >&2
    exit 2
    ;;
esac

if [[ -n $files ]]; then
  echo "$files"
elif [[ $1 != docker ]]; then
  # This repository always has such files, so an empty list means a broken search.
  echo "list-files: no file for '$1'" >&2
  exit 1
fi
