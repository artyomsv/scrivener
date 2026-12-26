#!/usr/bin/env bash
# Tests ci/release-pr.sh and ci/release-tag.sh without GitHub: a folder stands for it, and small programs
# with TEST- answers stand for gh, ci/release-check.sh, ci/merge-check.sh and the hook. The changelog tool
# is the real one. Then each planted fault in a copy of the scripts must turn the named case red.
# Needs bash, git, jq, node and unzip.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold texts like "$release".
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(cd "$(dirname "$0")/.." && pwd)
scripts=${SCRIPTS:-$root/ci}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
answers=$work/answers
github=$work/github
mine=$work/mine
cases=0
red=0

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

# shellcheck source=ci/planted-faults.sh
. "$root/ci/planted-faults.sh"

export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1 TEST_ANSWERS=$answers

save() { # One commit with all changes, on the master of "GitHub". Prints its ID
  git -C "$mine" add -A
  git -C "$mine" -c core.hooksPath=/dev/null commit -q -m TEST
  git -C "$mine" push -q origin HEAD:refs/heads/master
  git -C "$mine" rev-parse HEAD
}

make_repository() {
  mkdir -p "$mine" "$work/bin"
  git init -q --bare --object-format=sha256 -b master "$github"
  git init -q --object-format=sha256 -b master "$mine"
  git -C "$mine" config user.name TEST
  git -C "$mine" config user.email TEST@invalid
  git -C "$mine" remote add origin "$github"
  git -C "$root" archive HEAD README.md .gitignore .gitleaks.toml changelog.d ci tools/changelog tools/migrations |
    tar -x -C "$mine"
  cp "$scripts"/release-{pr,tag,tools}.sh "$mine/ci/"
  # "full-run" holds the exit code and the lines of the real one.
  cat >"$mine/ci/release-check.sh" <<'EOF'
#!/usr/bin/env bash
[[ $* == --full-run ]] || exit 2
sed 1d "$TEST_ANSWERS/full-run"
exit "$(head -n 1 "$TEST_ANSWERS/full-run")"
EOF
  cat >"$mine/ci/merge-check.sh" <<'EOF'
#!/usr/bin/env bash
echo "$*" >>"$TEST_ANSWERS/merge-check"
exit "$(cat "$TEST_ANSWERS/gates")"
EOF
  cat >"$mine/ci/hooks/pre-commit" <<'EOF'
#!/usr/bin/env bash
exit "$(cat "$TEST_ANSWERS/hook")"
EOF
  cat >"$work/bin/gh" <<'EOF'
#!/usr/bin/env bash
case "$1 $2" in
  "--version ") echo "gh version $(cat "$TEST_ANSWERS/gh") (1970-01-01)" ;;
  "auth status") ;;
  "pr create")
    [[ ! -e $TEST_ANSWERS/no-pr ]] || exit 1
    cp "${*: -1}" "$TEST_ANSWERS/text"
    echo "${*:1:$#-1}" >>"$TEST_ANSWERS/calls"
    ;;
  "workflow run") echo "$*" >>"$TEST_ANSWERS/calls" ;;
  *) exit 1 ;;
esac
EOF
  chmod +x "$work/bin/gh" "$mine/ci/"*.sh "$mine/ci/hooks/pre-commit"
  start=$(save)
  version=$(node "$mine/tools/changelog/changelog.mjs" next)
}

# Everything is right. A case then changes one answer.
reset() {
  local ref
  rm -rf "$answers"
  mkdir "$answers"
  echo 0 | tee "$answers/gates" >"$answers/hook"
  echo 2.107.0 >"$answers/gh"
  printf '1\ncommit %s\nRED  full_run_missing\n' "$start" >"$answers/full-run"
  git -C "$mine" checkout -q --force --detach "$start"
  git -C "$mine" clean -q -f -d
  for ref in $(git -C "$github" for-each-ref --format='%(refname)'); do
    [[ $ref == refs/heads/master ]] || git -C "$github" update-ref -d "$ref"
  done
  git -C "$github" update-ref refs/heads/master "$start"
}
run() { # script, word... Prints the exit code
  local code=0
  PATH="$work/bin:$PATH" "$mine/ci/$1" "${@:2}" >"$work/out" 2>&1 || code=$?
  echo "$code"
}
refs() { git -C "$github" for-each-ref --format='%(refname)' | grep -vxF refs/heads/master | paste -sd ' ' - || true; }
calls() { cat "$answers/calls" 2>/dev/null | cut -d ' ' -f 1-2 | paste -sd ' ' - || true; }
says() { if grep -qF "$1" "$work/out"; then echo yes; else cat "$work/out"; fi; }

test_pr() {
  local branch=refs/heads/release/v$version
  reset
  echo TEST >"$mine/TEST-other-work"
  same "a release pull request" 0 "$(run release-pr.sh "$version" --real)"
  same "it is one commit on the newest master" "$start" "$(git -C "$github" rev-parse "$branch^1")"
  same "it holds only the changelog" "CHANGELOG.md changelog.d releases.json" \
    "$(git -C "$github" diff --name-only "$branch^1" "$branch" | cut -d / -f 1 | sort -u | paste -sd ' ' -)"
  same "it goes from the branch to master" \
    "pr create --repo artyomsv/scrivener --base master --head release/v$version --title Release $version --body-file" \
    "$(head -n 1 "$answers/calls")"
  same "its text names the next step" 1 "$(grep -cF "ci/release-tag.sh $version --real" "$answers/text")"
  same "the full run starts for the image commit" \
    "workflow run nightly.yml --repo artyomsv/scrivener --ref master --field commit=$start" "$(sed -n 2p "$answers/calls")"
  same "the own folder does not change" "$start ?? TEST-other-work" \
    "$(git -C "$mine" rev-parse HEAD) $(git -C "$mine" status --porcelain)"
  rm "$answers/calls"
  same "a second release while the first one is open" 1 "$(run release-pr.sh "${version%.*}.99" --real)"
  same "it names the open one and starts nothing" "yes $branch" "$(says "a release is open: release/v$version.") $(refs)$(calls)"

  reset
  printf '0\ncommit %s\n' "$start" >"$answers/full-run"
  same "a candidate with a green full run" "0 pr create" "$(run release-pr.sh "$version" --real) $(calls)"
}
test_stop() {
  reset
  printf '1\nRED  no_candidate\n' >"$answers/full-run"
  same "no candidate stops it" 1 "$(run release-pr.sh "$version" --real)"
  same "no candidate: the code, and nothing is changed" "yes " "$(says "no candidate: no_candidate") $(refs)$(calls)"
  echo 2 >"$answers/full-run"
  same "a full run that cannot be read stops it" "1 " "$(run release-pr.sh "$version" --real) $(refs)$(calls)"
  reset
  echo 1 >"$answers/hook"
  same "a red hook stops it" "1 " "$(run release-pr.sh "$version" --real) $(refs)$(calls)"
  reset
  touch "$answers/no-pr"
  same "a pull request that does not open" 1 "$(run release-pr.sh "$version" --real)"
  same "then it says how to delete the branch" yes "$(says "git push origin --delete release/v$version")"
  reset
  echo 'if (process.argv[2] === "release") (await import("node:fs")).writeFileSync(path.join(root, "TEST.txt"), "TEST");' \
    >>"$mine/tools/changelog/changelog.mjs"
  save >/dev/null
  same "a change outside the changelog stops it" "1 " "$(run release-pr.sh "$version" --real) $(refs)$(calls)"
  reset
  same "a version that is too small" "1 " "$(run release-pr.sh 0.0.0 --real) $(refs)$(calls)"
  same "a version with a wrong form" 2 "$(run release-pr.sh "v$version" --real)"
  same "an unknown word" 2 "$(run release-pr.sh "$version" --real --TEST)"
  echo 2.99.9 >"$answers/gh"
  same "an old gh" "2 2" "$(run release-pr.sh "$version" --real) $(run release-tag.sh "$version" --real)"
}
test_dry() {
  reset
  same "a dry run" 0 "$(run release-pr.sh "$version" --dry-run)"
  same "a dry run changes nothing" "" "$(refs)$(calls)$(git -C "$mine" status --porcelain)"
  same "a dry run shows what a real one starts" yes "$(says "the full run of $start is not started")"
  printf '1\nRED  no_candidate\n' >"$answers/full-run"
  same "a dry run without a candidate" "0 yes" "$(run release-pr.sh "$version" --dry-run) $(says "a real start stops here")"
  merge_release
  same "a dry run of the tag" "0 " "$(run release-tag.sh "$version" --dry-run) $(refs)"
  same "a dry run of the tag asks for the gates" "--wait 30 $release" "$(cat "$answers/merge-check")"
}
# Everything is ready here, so only the missing word stops a real start.
test_word() {
  local words
  reset
  same "no word: no pull request" "2 yes " "$(run release-pr.sh "$version") $(says "say --dry-run to only look, or --real") $(refs)$(calls)"
  for words in "--real --dry-run" "--dry-run --real" "--real --real" "--way-back restore" "--REAL" "real"; do
    # shellcheck disable=SC2086 # More than one word is the case.
    same "a pull request with the words $words" "2 " "$(run release-pr.sh "$version" $words) $(refs)$(calls)"
  done
  merge_release
  same "no word: no tag" "2 yes " "$(run release-tag.sh "$version") $(says "say --dry-run to only look, or --real") $(refs)"
  for words in "--real --dry-run" "--dry-run --real" "--REAL" "real"; do
    # shellcheck disable=SC2086 # More than one word is the case.
    same "a tag with the words $words" "2 " "$(run release-tag.sh "$version" $words) $(refs)"
  done
}
merge_release() { # The release commit, and one more commit on master
  node "$mine/tools/changelog/changelog.mjs" release "$version" >/dev/null
  release=$(save)
  echo TEST >"$mine/TEST-later"
  later=$(save)
}
test_tag() {
  reset
  same "a version that is not on master" "1 " "$(run release-tag.sh "$version" --real) $(refs)"
  merge_release
  same "a good tag" 0 "$(run release-tag.sh "$version" --real)"
  same "the tag is on the release commit and not on the later one" "$release" "$(git -C "$github" rev-parse "v$version")"
  same "it waited for the gates of this commit" "--wait 30 $release" "$(cat "$answers/merge-check")"
  same "a tag is made once" "1 $release" "$(run release-tag.sh "$version" --real) $(git -C "$github" rev-parse "v$version")"
  git -C "$github" update-ref -d "refs/tags/v$version"
  node "$mine/tools/changelog/changelog.mjs" release "${version%%.*}.999.0" >/dev/null
  save >/dev/null
  same "a newer release does not move the older one" "0 $release" \
    "$(run release-tag.sh "$version" --real) $(git -C "$github" rev-parse "v$version")"
  reset
  merge_release
  echo 1 >"$answers/gates"
  same "a red gate gives no tag" "1 " "$(run release-tag.sh "$version" --real) $(refs)"
  echo 2 >"$answers/gates"
  same "gates that cannot be read give no tag" "1 " "$(run release-tag.sh "$version" --real) $(refs)"
  same "a tag with a wrong form" 2 "$(run release-tag.sh "$later" --real)"
}

find_fault() { # group, title of the case that must turn red, script, sed command
  local copy out code=0
  copy=$(mktemp -d "$work/planted.XXXX")
  cp "$scripts"/release-{pr,tag,tools}.sh "$copy/"
  sed -i "$4" "$copy/$3"
  if cmp -s "$copy/$3" "$scripts/$3"; then
    echo "the sed command changed nothing"
    return
  fi
  out=$(SCRIPTS=$copy "$self" "$1" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $2" <<<"$out"; then echo found; else echo "not found, exit $code"; fi
}
plant() { fault_later "$2" find_fault "$@"; }

only=${1:-}
make_repository
for group in pr stop dry word tag; do
  if [[ -z $only || $only == "$group" ]]; then "test_$group"; fi
done
if [[ -z ${SCRIPTS:-} ]]; then
  plant pr "a second release while the first one is open" release-pr.sh '/a release is open/d'
  plant pr "a candidate with a green full run" release-pr.sh 's/^if \[\[ $code -eq 1 \]\]; then/if true; then/'
  plant stop "no candidate: the code, and nothing is changed" release-pr.sh '/^\[\[ -z $no_candidate/d'
  plant stop "a red hook stops it" release-pr.sh 's/core.hooksPath=ci.hooks/core.hooksPath=TEST/'
  plant stop "a change outside the changelog stops it" release-pr.sh '/^\[\[ -z $others/d'
  plant stop "an old gh" release-tools.sh 's/== "$oldest" \]\]/== * ]]/'
  plant dry "a dry run changes nothing" release-pr.sh 's/^if \[\[ $mode != --real/if [[ $mode == TEST/'
  plant dry "a dry run of the tag" release-tag.sh 's/^if \[\[ $mode != --real/if [[ $mode == TEST/'
  plant word "no word: no pull request" release-pr.sh '/^\[\[ -n $mode/d;s/^if \[\[ $mode != --real/if [[ $mode == --dry-run/'
  plant word "a pull request with the words --dry-run --real" release-pr.sh '/^      \[\[ -z $mode/d'
  plant word "no word: no tag" release-tag.sh 's/^\[\[ $# -le 2 .*/true ||/;s/^if \[\[ $mode != --real/if [[ $mode == --dry-run/'
  plant word "a tag with the words --real --dry-run" release-tag.sh 's/^\[\[ $# -le 2 \&\& /[[ /'
  plant tag "the tag is on the release commit and not on the later one" release-tag.sh 's/^release=""/release=$master/;s/^  release=$commit/  true/;s/|| has_version "$release^1"/|| false/'
  plant tag "a newer release does not move the older one" release-tag.sh 's/^  release=$commit/  release=${release:-$commit}/;s/|| has_version "$release^1"/|| false/'
  plant tag "a red gate gives no tag" release-tag.sh '/^  1) stop/s/stop.*;;/;;/'
  plant tag "a tag is made once" release-tag.sh '/exists already/d;s/^git \(.*\) --force-with-lease=[^ ]*/true \1/;s/^  stop "the tag cannot.*/  true/'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
