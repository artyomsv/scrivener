#!/usr/bin/env bash
# Step 1 of a release (part 11, section 10.1; docs/runbooks/release.md). A person starts it on the own
# machine, so the repository stores no strong token, and the pull request starts the checks.
#
#   ci/release-pr.sh <version> --dry-run|--real [--way-back <class> --reason <text>]
#
# It writes the changelog on top of the newest master, pushes the branch release/v<version>, opens the
# pull request and starts the full run when the candidate has no green one. It works in a copy, so your
# folder can hold other work. --way-back and --reason go to the changelog tool.
# --dry-run changes nothing, here and on GitHub. It shows the text and what it would start. Only --real
# makes the branch and the pull request. Without one of the two words the script refuses to run.
# Needs git, gh with a login, jq, node and unzip.
# Exit code 0: good. 1: stopped before or at a step; the text says what to do. 2: wrong call or tool.
set -euo pipefail

repository=artyomsv/scrivener
max_text=60000 # bytes. GitHub refuses more than 65,536 characters in a pull request
here=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=ci/release-tools.sh
. "$here/release-tools.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

version=${1:-}
is_version "$version" || wrong "usage: $0 <version as 1.2.3> --dry-run|--real [--way-back <class> --reason <text>]"
shift
mode="" options=()
while [[ $# -gt 0 ]]; do
  case $1 in
    --dry-run | --real)
      [[ -z $mode ]] || wrong "say --dry-run or --real, and only once"
      mode=$1
      shift
      ;;
    --way-back | --reason)
      [[ $# -ge 2 && $2 != --* ]] || wrong "$1 needs a value"
      options+=("$1" "$2")
      shift 2
      ;;
    *) wrong "unknown word, see the head of this file" ;;
  esac
done
[[ -n $mode ]] || wrong "say --dry-run to only look, or --real to make the release pull request"
check_tools
check_origin
load_master

branch=release/v$version
open=$(git -C "$here" ls-remote --heads origin 'refs/heads/release/v*' | sed 's|.*refs/heads/||' | paste -sd ' ' -) ||
  stop "GitHub does not answer"
[[ -z $open ]] || stop "a release is open: $open. Merge or close it. Then delete its branch: git push origin --delete <branch>"

# The copy has the hooks of the newest master, and your name for the commit.
copy=$work/copy
# No clean-up in the background, because this copy is deleted at the end.
git clone --config maintenance.auto=false --quiet --shared --no-checkout "$(git -C "$here" rev-parse --show-toplevel)" "$copy"
git -C "$copy" checkout --quiet --detach "$master"
git -C "$copy" update-ref refs/remotes/origin/master "$master"
for name in user.name user.email; do
  value=$(git -C "$here" config "$name") || stop "git has no $name for the commit"
  git -C "$copy" config "$name" "$value"
done

node "$copy/tools/changelog/changelog.mjs" release "$version" ${options[@]+"${options[@]}"} ||
  stop "the changelog tool refuses this version. Nothing is changed"
node "$copy/tools/changelog/changelog.mjs" check-release "$version" >/dev/null ||
  stop "CHANGELOG.md and releases.json do not agree"
git -C "$copy" add --all
others=$(git -C "$copy" diff --cached --name-only --no-renames | grep -vE '^(CHANGELOG\.md$|releases\.json$|changelog\.d/)' || true)
[[ -z $others ]] || stop "the release would change more than the changelog"
node "$copy/tools/changelog/changelog.mjs" section "$version" >"$work/section"
{
  # Whole lines only. The branch has the whole text.
  LC_ALL=C awk -v max="$max_text" '{ size += length($0) + 1; if (size > max) exit; print }' "$work/section"
  if [[ $(wc -c <"$work/section") -gt $max_text ]]; then
    printf '\n**This text is cut, because it is too long for GitHub.** The whole text: https://github.com/%s/blob/%s/CHANGELOG.md, and after the merge https://github.com/%s/blob/master/CHANGELOG.md\n' \
      "$repository" "$branch" "$repository"
  fi
  # shellcheck disable=SC2016 # These signs are Markdown.
  printf '\n---\n\nMerge nothing that changes an image while this is open. After the merge: `ci/release-tag.sh %s --real`\n' "$version"
} >"$work/text"

# The release commit changes no image, so the candidate of master is the one of the release.
code=0
(cd "$copy" && ci/release-check.sh --full-run) >"$work/full-run" || code=$?
image=$(awk '$1 == "commit" { print $2 }' "$work/full-run")
no_candidate=""
if [[ $code -eq 1 && -z $image ]]; then
  no_candidate=$(awk '$1 == "RED" { print $2 }' "$work/full-run")
  image=none
  [[ $no_candidate =~ ^[a-z_]+$ ]] || image=""
fi
# Every other answer is unknown, and unknown is never green.
[[ ($code -eq 0 || $code -eq 1) && $image =~ ^([0-9a-f]{64}|none)$ ]] ||
  stop "the candidate or the full run cannot be read. Nothing is changed"

if [[ $mode != --real ]]; then
  cat "$work/text"
  echo
  echo "dry run: the branch $branch and its pull request are not made"
  if [[ -n $no_candidate ]]; then
    echo "dry run: a real start stops here, because master has no candidate: $no_candidate"
  elif [[ $code -eq 1 ]]; then
    echo "dry run: the full run of $image is not started"
  fi
  exit
fi
[[ -z $no_candidate ]] || stop "master has no candidate: $no_candidate (part 11, section 9.3). Nothing is changed"

git -C "$copy" -c core.hooksPath=ci/hooks commit --quiet --message "Release $version" ||
  stop "the commit is refused. Nothing is changed on GitHub"
# The empty value: only when nobody made this branch in the meantime.
printf '[remote "github"]\n\turl = %s\n' "$address" >>"$copy/.git/config"
git -C "$copy" push --quiet --force-with-lease="refs/heads/$branch:" github \
  "HEAD:refs/heads/$branch" || stop "the branch cannot be pushed"
gh pr create --repo "$repository" --base master --head "$branch" --title "Release $version" --body-file "$work/text" ||
  stop "the pull request is not open, but the branch is there. Delete it before the next try: git push origin --delete $branch"
if [[ $code -eq 1 ]]; then
  gh workflow run nightly.yml --repo "$repository" --ref master --field "commit=$image" ||
    stop "the full run did not start. Start it: gh workflow run nightly.yml -f commit=$image"
  echo "release-pr: the full run of $image starts now. It needs up to 45 minutes"
fi
echo "release-pr: next step after the merge: ci/release-tag.sh $version --real"
