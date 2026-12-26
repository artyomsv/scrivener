#!/usr/bin/env bash
# Step 4 of a release (part 11, section 10.1; docs/runbooks/release.md). A person starts it on the own
# machine after the merge of the release pull request.
#
#   ci/release-tag.sh <version> --dry-run|--real
#
# It finds the commit on master that added the version to releases.json, waits for its gates, and puts the
# tag v<version> on it. Nobody types a commit, so the tag cannot get to a later one. The tag starts
# release.yml. --dry-run does all of it but the tag. Only --real sets the tag, and without one of the two
# words the script refuses to run.
# Needs git, gh with a login, jq, node and unzip.
# Exit code 0: good. 1: stopped, and no tag is made. 2: wrong call or tool.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=ci/release-tools.sh
. "$here/release-tools.sh"
wait_minutes=30 # (T)

version=${1:-}
mode=${2:-}
is_version "$version" || wrong "usage: $0 <version as 1.2.3> --dry-run|--real"
[[ $# -le 2 && ($mode == --dry-run || $mode == --real) ]] ||
  wrong "say --dry-run to only look, or --real to set the tag: $0 <version> --dry-run|--real"
check_tools
check_origin
load_master
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

has_version() { # commit
  git -C "$here" cat-file blob "$1:releases.json" 2>/dev/null |
    jq --exit-status --arg version "$version" 'any(.releases[]; .version == $version)' >/dev/null 2>&1
}

tag=v$version
found=$(git -C "$here" ls-remote --tags origin "refs/tags/$tag") || stop "GitHub does not answer"
[[ -z $found ]] || stop "the tag $tag exists already. A version is used once"

has_version "$master" || stop "no commit on master has this version. Is the release pull request merged?"
# From the newest commit back to the last one that has the version. The one before it does not have it.
release=""
while read -r commit; do
  has_version "$commit" || break
  release=$commit
done < <(git -C "$here" rev-list --first-parent "$master" -- ':(top)releases.json')
if [[ -z $release ]] || has_version "$release^1"; then stop "the commit that added this version is not clear"; fi
echo "release-tag: $version is the commit $release"

# From the newest master too: an old folder could know fewer gates.
git -C "$here/.." archive "$master" ci/merge-check.sh ci/trusted-runs.sh ci/required-checks | tar -x -C "$work" ||
  stop "the check of the gates cannot be read"
code=0
"$work/ci/merge-check.sh" --wait "$wait_minutes" "$release" || code=$?
case $code in
  0) ;;
  1) stop "a gate of this commit is red or did not end. No tag is made" ;;
  *) stop "the gates cannot be read. No tag is made" ;;
esac

if [[ $mode != --real ]]; then
  echo "dry run: the tag $tag is not made"
  exit
fi
# The empty value: only when nobody made this tag in the meantime.
git -C "$here" push --quiet --force-with-lease="refs/tags/$tag:" origin "$release:refs/tags/$tag" ||
  stop "the tag cannot be pushed"
echo "release-tag: $tag is set. Next: approve the run of release.yml, https://github.com/artyomsv/scrivener/actions/workflows/release.yml"
