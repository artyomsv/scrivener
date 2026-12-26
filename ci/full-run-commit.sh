#!/usr/bin/env bash
# Prints the commit that the full run tests (part 11, section 4.6). It is the newest commit of master, or
# the one that a person typed. A typed commit must be a full ID on master, because GitHub also serves
# commits of forks under the address of this repository (part 11, section 3, rule 12).
#
#   ci/full-run-commit.sh [typed commit]
#
# Needs the whole history of master as origin/master. A bad text is never printed.
# Exit code 0: found. 1: the typed commit is refused. 2: wrong call, or no history.
set -euo pipefail
export GIT_NO_REPLACE_OBJECTS=1

stop() { # exit code, text
  echo "full-run-commit: $2" >&2
  exit "$1"
}

[[ $# -le 1 ]] || stop 2 "usage: $0 [commit]"
newest=$(git rev-parse --verify --quiet 'refs/remotes/origin/master^{commit}') || stop 2 "there is no origin/master"
[[ $(git rev-parse --is-shallow-repository) == false ]] || stop 2 "this folder has not the whole history of master"
commit=${1:-$newest}
[[ $commit =~ ^[0-9a-f]{64}$ ]] || stop 1 "give one full commit ID with 64 characters"
git merge-base --is-ancestor "$commit" "$newest" 2>/dev/null || stop 1 "this commit is not on master"
echo "$commit"
