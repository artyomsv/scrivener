#!/usr/bin/env bash
# For ci/release-pr.sh and ci/release-tag.sh: what both need. The script that reads it has set $here.
set -euo pipefail

here=${here:?set by the script}
me=$(basename "$0" .sh)
stop() {
  echo "$me: $1" >&2
  exit 1
}
wrong() {
  echo "$me: $1" >&2
  exit 2
}
is_version() { [[ $1 =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]; }

check_tools() {
  local tool found
  # An older gh cannot read a repository with SHA-256 (part 11, section 13).
  local oldest=2.107.0
  for tool in git gh jq node unzip; do
    command -v "$tool" >/dev/null || wrong "the program $tool is missing"
  done
  found=$(gh --version | sed -nE '1s/^gh version ([0-9]+\.[0-9]+\.[0-9]+).*/\1/p')
  [[ -n $found && $(printf '%s\n' "$oldest" "$found" | sort -V | head -n 1) == "$oldest" ]] ||
    wrong "gh ${found:-without a version} is too old, it must be $oldest or newer"
  gh auth status --active >/dev/null 2>&1 || wrong "gh has no login: gh auth login"
}

check_origin() { # Sets $address. It can hold a token, so it is in no argument of our own commands and in no text
  address=$(git -C "$here" config --get-all remote.origin.url || true)
  local form='^(https://([^/@[:space:]]+@)?github\.com/|git@github\.com:|ssh://git@github\.com/)artyomsv/scrivener(\.git)?/?$'
  [[ $address =~ $form ]] || stop "origin is not artyomsv/scrivener on GitHub. Nothing is changed"
  [[ -z $(git -C "$here" config --get-all remote.origin.pushurl || true) ]] ||
    stop "origin has another address for a push (pushurl). Nothing is changed"
}

load_master() { # Sets $master to its newest commit on GitHub
  [[ $(git -C "$here" rev-parse --is-shallow-repository) == false ]] || wrong "this folder has not the whole history"
  git -C "$here" fetch --quiet origin '+refs/heads/master:refs/remotes/origin/master' || stop "GitHub does not answer"
  # shellcheck disable=SC2034 # Both scripts read it.
  master=$(git -C "$here" rev-parse --verify 'refs/remotes/origin/master^{commit}')
}
