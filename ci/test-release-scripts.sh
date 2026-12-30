#!/usr/bin/env bash
# Tests ci/release-pr.sh, ci/release-tag.sh and ci/release-practice.sh without GitHub: a folder stands for it, and small programs
# with TEST- answers stand for gh, ci/release-check.sh, ci/merge-check.sh and the hook. The changelog tool
# is the real one. Then each planted fault in a copy of the scripts must turn the named case red.
# Needs bash, git, jq, node and unzip.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold texts like "$release".
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(cd "$(dirname "$0")/.." && pwd)
scripts=${SCRIPTS:-$root/ci}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
answers=$work/answers
github=$work/github
mine=$work/mine
secret_address=https://TEST-user:TEST-word@github.com/artyomsv/scrivener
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

export GIT_CONFIG_GLOBAL=$work/gitconfig GIT_CONFIG_NOSYSTEM=1 TEST_ANSWERS=$answers TEST_GITHUB=$github

save() { # One commit with all changes, on the master of "GitHub". Prints its ID
  git -C "$mine" add -A
  git -C "$mine" -c core.hooksPath=/dev/null commit -q -m TEST
  git -C "$mine" push -q origin HEAD:refs/heads/master
  git -C "$mine" rev-parse HEAD
}

make_repository() {
  mkdir -p "$mine" "$work/bin"
  # A push does not give the settings of ci/quiet-git.sh to the other side.
  git config --global maintenance.auto false
  git init -q --bare --object-format=sha256 -b master "$github"
  git init -q --object-format=sha256 -b master "$mine"
  git -C "$mine" config user.name TEST
  git -C "$mine" config user.email TEST@invalid
  # The scripts see these addresses, and git goes to the folder. So a wrong one also has an answer, and only
  # the check of the script can stop it. A push to the address with a token finds a closed port.
  local address
  for address in https://github.com/artyomsv/scrivener https://github.com/TEST/scrivener \
    https://test.invalid/artyomsv/scrivener "$secret_address"; do
    git config --global --add "url.$github.insteadOf" "$address"
  done
  git config --global "url.https://TEST-user:TEST-word@127.0.0.1:1/.pushInsteadOf" "$secret_address"
  git -C "$mine" remote add origin https://github.com/artyomsv/scrivener
  git -C "$root" archive HEAD README.md .gitignore .gitleaks.toml changelog.d ci tools/changelog tools/migrations |
    tar -x -C "$mine"
  cp "$scripts"/release-{pr,tag,tools,practice}.sh "$mine/ci/"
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
if [[ -e $TEST_ANSWERS/race ]]; then git -C "$TEST_GITHUB" update-ref "$(<"$TEST_ANSWERS/race")" refs/heads/master; fi
exit "$(cat "$TEST_ANSWERS/gates")"
EOF
  cat >"$mine/ci/hooks/pre-commit" <<'EOF'
#!/usr/bin/env bash
if [[ -e $TEST_ANSWERS/race ]]; then
  env -u GIT_DIR -u GIT_INDEX_FILE -u GIT_WORK_TREE git -C "$TEST_GITHUB" update-ref "$(<"$TEST_ANSWERS/race")" refs/heads/master
fi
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
    [[ $(wc -c <"$TEST_ANSWERS/text") -le 65536 ]] || exit 1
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
  local code
  reset
  printf '1\nRED  no_candidate\n' >"$answers/full-run"
  same "no candidate stops it" 1 "$(run release-pr.sh "$version" --real)"
  same "no candidate: the code, and nothing is changed" "yes " "$(says "no candidate: no_candidate") $(refs)$(calls)"
  # "1" alone, a code of a program that was stopped, and green without a commit
  for code in 2 1 137 0; do
    echo "$code" >"$answers/full-run"
    same "an unknown answer about the full run stops it: $code" "1 " "$(run release-pr.sh "$version" --real) $(refs)$(calls)"
  done
  printf '137\ncommit %s\n' "$start" >"$answers/full-run"
  same "a stopped check with a commit stops it too" "1 " "$(run release-pr.sh "$version" --real) $(refs)$(calls)"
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
# Somebody makes the branch or the tag after the first look. Only the push itself can see it.
test_race() {
  reset
  echo "refs/heads/release/v$version" >"$answers/race"
  same "a branch that appears later stays as it is" "1 $start " \
    "$(run release-pr.sh "$version" --real) $(git -C "$github" rev-parse "refs/heads/release/v$version") $(calls)"
  reset
  merge_release
  echo "refs/tags/v$version" >"$answers/race"
  same "a tag that appears later stays as it is" "1 $later" \
    "$(run release-tag.sh "$version" --real) $(git -C "$github" rev-parse "refs/tags/v$version")"
}
test_place() {
  local address other="origin is not artyomsv/scrivener"
  reset
  for address in https://github.com/TEST/scrivener https://test.invalid/artyomsv/scrivener "$github"; do
    git -C "$mine" config remote.origin.url "$address"
    same "origin is another place: ${address##*://}" "1 yes 1 yes " \
      "$(run release-pr.sh "$version" --real) $(says "$other") $(run release-tag.sh "$version" --real) $(says "$other") $(refs)$(calls)"
  done
  git -C "$mine" config remote.origin.url "$secret_address"
  same "a push that fails does not write the token: the branch" "1 yes 0" \
    "$(run release-pr.sh "$version" --real) $(says "the branch cannot be pushed") $(grep -c TEST-word "$work/out")"
  git -C "$mine" config remote.origin.url https://github.com/artyomsv/scrivener
  merge_release
  git -C "$mine" config remote.origin.url "$secret_address"
  same "a push that fails does not write the token: the tag" "1 yes 0" \
    "$(run release-tag.sh "$version" --real) $(says "the tag cannot be pushed") $(grep -c TEST-word "$work/out")"
  reset
  git -C "$mine" config remote.origin.url https://github.com/artyomsv/scrivener
  git -C "$mine" config remote.origin.pushurl "$github"
  same "origin has another place for a push" "1 1 " \
    "$(run release-pr.sh "$version" --real) $(run release-tag.sh "$version" --real) $(refs)$(calls)"
  git -C "$mine" config --unset remote.origin.pushurl
  merge_release
  printf '#!/usr/bin/env bash\nexit 0\n' >"$mine/ci/merge-check.sh"
  echo 1 >"$answers/gates"
  same "the check of the gates comes from master, not from the folder" "1 " "$(run release-tag.sh "$version" --real) $(refs)"
}
test_long() {
  local number
  reset
  for number in {1..300}; do
    printf -- '---\nheadline: TEST-%s works\nupgrade: none\n---\n\n- %s\n' "$number" "$(printf 'a sentence without a meaning %.0s' {1..9})" \
      >"$mine/changelog.d/added-test-$number.md"
  done
  save >/dev/null
  same "a text that is too long: a dry run shows the cut" "0 yes" \
    "$(run release-pr.sh "$version" --dry-run) $(says "This text is cut")"
  same "a text that is too long is cut, and the pull request opens" "0 1" \
    "$(run release-pr.sh "$version" --real) $(grep -F "/blob/release/v$version/CHANGELOG.md" "$answers/text" | grep -cF /blob/master/CHANGELOG.md)"
  same "the next step is still in it" 1 "$(grep -cF "ci/release-tag.sh $version --real" "$answers/text")"
  same "the branch has the whole text" 300 "$(git -C "$github" show "refs/heads/release/v$version:CHANGELOG.md" | grep -c 'TEST-[0-9]')"
}

# Everything is ready here, so only the missing word stops a real start.
test_word() {
  local words
  reset
  same "no word: no pull request" "2 yes " "$(run release-pr.sh "$version") $(says "say --dry-run to only look, or --real") $(refs)$(calls)"
  for words in "--real --dry-run" "--dry-run --real" "--real --real" "--way-back restore" "--way-back --dry-run --real" "--REAL" "real"; do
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

# The dry run for a double click. Everything is ready here, so a real start would work.
test_practice() {
  local word newest
  reset
  same "practice: Enter starts only the dry run on GitHub" "0 workflow run" \
    "$(run release-practice.sh <<<"") $(refs)$(calls)"
  same "practice: it names no commit and no version" "workflow run release.yml --repo artyomsv/scrivener --ref master" \
    "$(cat "$answers/calls")"
  same "practice: it shows what a real release would do" yes \
    "$(says "dry run: the branch release/v$version and its pull request are not made")"
  reset
  same "practice: without Enter nothing starts" "1 yes " \
    "$(run release-practice.sh </dev/null) $(says "STOPPED. No release was made.") $(refs)$(calls)"
  for word in --real --dry-run ""; do
    same "practice: it takes no word: '$word'" "2 " "$(run release-practice.sh "$word" <<<"") $(refs)$(calls)"
  done
  echo 2.99.9 >"$answers/gh"
  same "practice: a fault of the first script stops it" "2 " "$(run release-practice.sh <<<"") $(refs)$(calls)"
  reset
  echo TEST >"$mine/TEST-newer"
  newest=$(save)
  git -C "$mine" checkout -q --detach "$start"
  same "practice: it takes the newest master" "0 $newest" \
    "$(run release-practice.sh <<<"") $(git -C "$mine" rev-parse HEAD)"
  git -C "$mine" checkout -q -B TEST-other "$start"
  same "practice: it ends on master, also from another branch" "0 master" \
    "$(run release-practice.sh <<<"") $(git -C "$mine" branch --show-current)"
  git -C "$mine" checkout -q -B TEST-other "$start"
  echo TEST-change >>"$mine/README.md"
  same "practice: a changed file without a commit stays" "0 TEST-change" \
    "$(run release-practice.sh <<<"") $(tail -n 1 "$mine/README.md")"
  same "practice: the file for Windows starts this script" "1 0" \
    "$(grep -cF '"%~dp0release-practice.sh"' "$scripts/release-practice.cmd") $(grep -c -e --real "$scripts/release-practice.cmd")"
}

find_fault() { # group, title of the case that must turn red, script, sed command
  local copy out code=0
  copy=$(mktemp -d "$work/planted.XXXX")
  cp "$scripts"/release-{pr,tag,tools,practice}.sh "$scripts/release-practice.cmd" "$copy/"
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
for group in pr stop dry word race place long practice tag; do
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
  plant word "a pull request with the words --way-back --dry-run --real" release-pr.sh 's/ && $2 != --\*//'
  plant tag "the tag is on the release commit and not on the later one" release-tag.sh 's/^release=""/release=$master/;s/^  release=$commit/  true/;s/|| has_version "$release^1"/|| false/'
  plant tag "a newer release does not move the older one" release-tag.sh 's/^  release=$commit/  release=${release:-$commit}/;s/|| has_version "$release^1"/|| false/'
  plant tag "a red gate gives no tag" release-tag.sh '/^  1) stop/s/stop.*;;/;;/'
  plant tag "a tag is made once" release-tag.sh '/exists already/d;s/^git \(.*\) --force-with-lease=[^ ]*/true \1/;s/^  stop "the tag cannot.*/  true/'
  plant race "a branch that appears later stays as it is" release-pr.sh 's/--force-with-lease=[^ ]*/--force/'
  plant race "a tag that appears later stays as it is" release-tag.sh 's/--force-with-lease=[^ ]*/--force/'
  plant stop "an unknown answer about the full run stops it: 1" release-pr.sh '/^  \[\[ $no_candidate =~/d'
  plant stop "an unknown answer about the full run stops it: 137" release-pr.sh '/^\[\[ ($code -eq 0/,/cannot be read/d'
  plant place "origin is another place: github.com/TEST/scrivener" release-tools.sh '/^  \[\[ $address =~/d'
  plant place "a push that fails does not write the token: the branch" release-pr.sh 's/the branch cannot be pushed/& $address/'
  plant place "a push that fails does not write the token: the tag" release-tag.sh 's/the tag cannot be pushed/& $address/'
  plant place "origin has another place for a push" release-tools.sh '/^  \[\[ -z $(git.*pushurl/,/stop/d'
  plant place "the check of the gates comes from master, not from the folder" release-tag.sh 's|^"$work/ci/merge|"$here/merge|'
  plant long "a text that is too long is cut, and the pull request opens" release-pr.sh 's/^max_text=60000/max_text=600000/'
  plant practice "practice: Enter starts only the dry run on GitHub" release-practice.sh 's/ --dry-run$/ --real/'
  plant practice "practice: without Enter nothing starts" release-practice.sh '/^  read /d'
  plant practice "practice: it takes no word: '--real'" release-practice.sh 's/^  if \[\[ $# -gt 0 /  if [[ $# -gt 9 /'
  plant practice "practice: a fault of the first script stops it" release-practice.sh 's/ --dry-run$/& || true/'
  plant practice "practice: it takes the newest master" release-practice.sh '/^  git pull/d'
  plant practice "practice: it ends on master, also from another branch" release-practice.sh '/^  git switch master$/d'
  plant practice "practice: a changed file without a commit stays" release-practice.sh 's/^  git switch master$/  git switch --discard-changes master/'
  plant practice "practice: the file for Windows starts this script" release-practice.cmd 's/practice.sh"/TEST.sh"/'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
