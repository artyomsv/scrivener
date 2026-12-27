#!/usr/bin/env bash
# Red when a pull request stands on another branch than master and does not hold the newest commit of
# that branch (part 11, section 3). GitHub gives the run a join of the two. When the base changes to
# master later, no workflow starts again. So the files that were tested must be the files of the branch.
# With master as the base an older commit is fine: master tests each merge.
#
#   ci/base-check.sh <name of the base> <tested commit> <newest commit of the pull request>
#
# Exit code 0: fine. 1: the branch needs a join. 2: the commits cannot be compared.
set -euo pipefail

[[ $# -eq 3 && -n $1 ]] || {
  echo "usage: $0 <name of the base> <tested commit> <head>" >&2
  exit 2
}
if [[ $1 == master ]]; then
  echo "base-check: the base is master"
  exit
fi
code=0
git diff --quiet --no-ext-diff --end-of-options "$2" "$3" -- || code=$?
case $code in
  0) echo "base-check: the tested files are the files of this branch" ;;
  1)
    # Without the name of the base, because it is foreign text.
    echo "base-check: the base of this pull request is not master, and its newest commit is not in this branch." >&2
    echo "Merge the base branch into this branch and push. Or change the base to master, then push a commit." >&2
    exit 1
    ;;
  *)
    echo "base-check: cannot compare the two commits" >&2
    exit 2
    ;;
esac
