#!/usr/bin/env bash
# Tests ci/find-candidate.sh without GitHub and without a registry: a small program stands for gh and
# gives TEST- answers, and a small repository stands for master. Needs bash, git, jq, zip and unzip.
# Then each planted fault in a copy of the scripts must turn the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold texts like "$image".
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
scripts=${SCRIPTS:-$(dirname "$self")}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
answers=$work/answers
repo=$work/repo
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
. "$(dirname "$self")/planted-faults.sh"

export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=TEST GIT_AUTHOR_EMAIL=TEST@invalid GIT_COMMITTER_NAME=TEST GIT_COMMITTER_EMAIL=TEST@invalid

# A list that nobody planted is empty. All other answers must be there.
mkdir -p "$work/bin"
cat >"$work/bin/gh" <<'GH'
#!/usr/bin/env bash
address=${*: -1}
case ${address#repos/artyomsv/scrivener/actions/} in
  workflows/images.yml/runs\?head_sha=*) file=runs empty='{"workflow_runs": []}' ;;
  workflows/images.yml/runs\?event=workflow_dispatch\&branch=master\&*) file=by-hand empty='{"workflow_runs": []}' ;;
  artifacts\?name=candidate-*) file=artifacts empty='{"artifacts": []}' ;;
  runs/*) file=run.${address##*/} empty="" ;;
  artifacts/*/zip)
    file=${address%/zip}
    file=zip.${file##*/} empty=""
    ;;
  *) exit 1 ;;
esac
case $file in
  runs | artifacts)
    [[ $address =~ [0-9a-f]{64} ]] && file=$file.${BASH_REMATCH[0]}
    ;;
esac
[[ ! -e $TEST_ANSWERS/$file ]] || exec cat "$TEST_ANSWERS/$file"
[[ -n $empty ]] && echo "$empty"
GH
printf '#!/usr/bin/env bash\necho 1970-01-01T00:00:00Z\n' >"$work/bin/date"
chmod +x "$work/bin/"*

save() { # path... One commit that changes these files. Prints its ID
  local path
  for path in "$@"; do
    mkdir -p "$(dirname "$repo/$path")"
    echo TEST >>"$repo/$path"
  done
  git -C "$repo" add -A
  git -C "$repo" commit -q -m TEST
  git -C "$repo" rev-parse HEAD
}
master_is() { # commit
  git -C "$repo" update-ref refs/remotes/origin/master "$1"
}
documents() { # number, commit. Prints the last one of so many commits with one document each
  local number
  for ((number = 1; number <= $1; number++)); do
    printf 'commit refs/heads/documents\ncommitter TEST <TEST@invalid> 0 +0000\ndata 4\nTEST\n'
    [[ $number -gt 1 ]] || printf 'from %s\n' "$2"
    printf 'M 100644 inline docs/TEST-steps.md\ndata %s\n%s\n' "${#number}" "$number"
  done | git -C "$repo" fast-import --quiet --force
  git -C "$repo" rev-parse refs/heads/documents
}

git init -q --object-format=sha256 -b master "$repo"
mkdir -p "$repo/ci" "$repo/deploy/images"
cp "$scripts/find-candidate.sh" "$scripts/trusted-runs.sh" "$scripts/image-names.sh" "$repo/ci"
printf '# TEST\ndocs/\nchangelog.d/\nCHANGELOG.md\nreleases.json\n*.md\n' >"$repo/ci/no-image-input"
printf 'target "test-a" {}\ntarget "base-test" {}\ntarget "test-b" {}\n' >"$repo/deploy/images/docker-bake.hcl"
first=$(save docs/TEST-a.md)
image=$(save ui/TEST.ts docs/TEST-a.md)
release=$(save docs/TEST-b.md changelog.d/TEST.md)
release=$(save CHANGELOG.md releases.json README.md)
module_text=$(save agent/TEST.md)
product=$(save vault-service/TEST.java docs/TEST-a.md)
last=$(save docs/TEST-c.md)
git -C "$repo" checkout -q -b TEST-side "$release"
side=$(save docs/TEST-d.md)
git -C "$repo" checkout -q master
git -C "$repo" merge -q --no-ff -m TEST TEST-side
merged=$(git -C "$repo" rev-parse HEAD)
git -C "$repo" checkout -q -b TEST-fork "$release"
foreign=$(save docs/TEST-e.md)
git -C "$repo" checkout -q master
master_is "$merged"

digest() { # one sign
  printf 'sha256:%064d' 0 | tr 0 "$1"
}
# A green run of our master for the image commit. The last argument changes it.
run() { # number, change
  jq --null-input --compact-output --argjson id "$1" --arg commit "$image" '
    {id: $id, path: ".github/workflows/images.yml", event: "push", head_branch: "master", head_sha: $commit,
      run_attempt: 1, status: "completed", conclusion: "success", created_at: "1970-01-01T00:00:00Z",
      repository: {full_name: "artyomsv/scrivener"}, head_repository: {full_name: "artyomsv/scrivener"}}
    | '"${2:-.}"
}
runs() { # file, run...
  printf '%s\n' "${@:2}" | jq --slurp '{workflow_runs: .}' >"$answers/$1"
}
candidate() { # run, change. Writes the file candidate.json
  jq --null-input --argjson run "$1" --arg commit "$image" --arg a "$(digest a)" --arg b "$(digest b)" --arg c "$(digest c)" '
    {candidateVersion: 1, commit: $commit, run: $run, attempt: 1,
      images: [{name: "test-b", digest: $b, builtFrom: $commit}, {name: "test-a", digest: $a, builtFrom: $commit}],
      bases: [{name: "base-test", digest: $c}],
      checks: {scan: "passed", imageRules: "passed", stack: "passed", browser: "passed"}}
    | '"${2:-.}" >"$work/candidate.json"
}
# The artifact of a run, with the number <run>0, from the files that are named. A run has only one here.
artifact() { # run, change of the answer, file...
  local id=${1}0 files=("${@:3}")
  [[ ${#files[@]} -gt 0 ]] || files=("$work/candidate.json")
  rm -f "$work/new.zip"
  zip -q -j "$work/new.zip" "${files[@]}"
  mv "$work/new.zip" "$answers/zip.$id"
  jq --null-input --argjson id "$id" --argjson run "$1" --arg name "candidate-$image" \
    --argjson bytes "$(wc -c <"$answers/zip.$id")" --arg hash "sha256:$(sha256sum <"$answers/zip.$id" | cut -d ' ' -f 1)" '
    {id: $id, name: $name, size_in_bytes: $bytes, digest: $hash, expired: false,
      expires_at: "1970-04-01T00:00:00Z", workflow_run: {id: $run}}
    | '"${2:-.}" >"$answers/artifact.$1"
  jq --slurp '{artifacts: .}' "$answers"/artifact.* >"$answers/artifacts.$image"
}
start() { # Run 7 of the push made a candidate
  rm -rf "$answers"
  mkdir "$answers"
  run_is .
  candidate 7
  artifact 7
}
run_is() { # change of run 7
  runs "runs.$image" "$(run 7 "$1")"
  run 7 "$1" >"$answers/run.7"
}
second_run() { # change of run 8, which a person started for the image commit. It has a candidate too
  local by_hand='.event = "workflow_dispatch" | .head_sha = "'"$last"'" | '
  runs by-hand "$(run 8 "$by_hand $1")"
  run 8 "$by_hand $1" >"$answers/run.8"
  candidate 8
  artifact 8
}
answer_of() { # commit. Prints the exit code and all lines
  local out code=0
  out=$(PATH="$work/bin:$PATH" TEST_ANSWERS=$answers "$repo/ci/find-candidate.sh" "$@" 2>/dev/null) || code=$?
  echo "$code $out"
}
found() { # run
  printf '0 commit %s\nrun %s 1\nimage test-b %s\nimage test-a %s\nbase base-test %s' \
    "$image" "$1" "$(digest b)" "$(digest a)" "$(digest c)"
}

test_walk() {
  local long
  start
  same "a release commit finds the digests of its parent" "$(found 7)" "$(answer_of "$release")"
  same "the image commit finds its own digests" "$(found 7)" "$(answer_of "$image")"
  same "a changed product file finds none" "1 no_candidate" "$(answer_of "$product")"
  same "a changed Markdown file inside a module finds none" "1 no_candidate" "$(answer_of "$module_text")"
  same "documents after a changed product file find none" "1 no_candidate" "$(answer_of "$last")"
  same "the first commit of all is an image commit" "1 no_candidate" "$(answer_of "$first")"
  same "a commit of a fork" "1 not_on_master" "$(answer_of "$foreign")"
  same "a commit of a merged branch was never master" "1 not_on_master" "$(answer_of "$side")"
  same "a commit that does not exist" "1 not_on_master" "$(answer_of "$(printf '1%.0s' {1..64})")"
  same "a short commit ID" "2 bad_commit_id" "$(answer_of "${release:0:40}")"
  same "a name instead of a commit" "2 bad_commit_id" "$(answer_of master)"
  same "an option instead of a commit" "2 bad_commit_id" "$(answer_of --all)"
  same "no commit" "2 bad_commit_id" "$(answer_of)"
  long=$(documents 100 "$image")
  master_is "$long"
  same "99 commits with documents are not too many" "$(found 7)" "$(answer_of "$(git -C "$repo" rev-parse "$long^")")"
  same "100 commits with documents are too many" "1 no_image_commit" "$(answer_of "$long")"
  master_is "$merged"
  git -C "$repo" update-ref refs/replace/"$product" "$release"
  same "a planted replacement of a commit changes nothing" "1 no_candidate" "$(answer_of "$product")"
  git -C "$repo" update-ref -d refs/replace/"$product"
  echo "$image" >"$repo/.git/shallow"
  same "a folder with a part of the history" "2 history_incomplete" "$(answer_of "$release")"
  rm "$repo/.git/shallow"
  git -C "$repo" update-ref -d refs/remotes/origin/master
  git -C "$repo" tag origin/master "$merged"
  same "a tag with the name origin/master is not master" "2 history_incomplete" "$(answer_of "$release")"
  git -C "$repo" tag -d origin/master >/dev/null
  master_is "$merged"
}

foreign_run() { # title, change
  start
  run_is "$2"
  same "$1 is no proof" "1 foreign_run" "$(answer_of "$release")"
}

test_runs() {
  foreign_run "a run of a fork with a branch master" '.head_repository.full_name = "TEST/scrivener"'
  foreign_run "a run of a deleted fork" '.head_repository = null'
  foreign_run "another workflow with the same name" '.name = "Images" | .path = ".github/workflows/TEST-images.yml"'
  foreign_run "a run of a pull request" '.event = "pull_request"'
  foreign_run "a run of another branch" '.head_branch = "TEST-branch"'
  start
  run_is '.conclusion = "cancelled"'
  same "a cancelled run with an artifact" "1 run_cancelled" "$(answer_of "$release")"
  rm "$answers/artifacts.$image"
  same "a cancelled run" "1 run_cancelled" "$(answer_of "$release")"
  run_is '.conclusion = "failure"'
  same "a red run" "1 run_failed" "$(answer_of "$release")"
  start
  run_is '.conclusion = "failure"'
  same "a red run with an artifact" "1 run_failed" "$(answer_of "$release")"
  run_is '.status = "in_progress" | .conclusion = null'
  same "a run without an end" "3 build_runs" "$(answer_of "$release")"
  start
  runs "runs.$image"
  run 7 '.status = "in_progress" | .conclusion = null' >"$answers/run.7"
  same "a run that starts again after the first question" "3 build_runs" "$(answer_of "$release")"
  start
  run_is ".head_sha = \"$product\""
  same "a run of the push of another commit" "1 wrong_commit" "$(answer_of "$release")"
}

test_second_run() {
  start
  second_run .
  same "two green runs of one commit" "1 two_candidates" "$(answer_of "$release")"
  run_is '.conclusion = "cancelled"'
  same "a start by hand after a cancelled run" "$(found 8)" "$(answer_of "$release")"
  second_run '.head_repository.full_name = "TEST/scrivener"'
  same "a run by hand in a fork does not hide the reason" "1 run_cancelled" "$(answer_of "$release")"
  second_run '.status = "queued" | .conclusion = null'
  rm "$answers/artifact.8" "$answers/artifacts.$image"
  same "a start by hand without an end" "3 build_runs" "$(answer_of "$release")"
  start
  second_run .
  run_is '.conclusion = "cancelled"'
  candidate 8 ".commit = \"$product\""
  artifact 8
  same "a start by hand for another commit" "1 wrong_commit" "$(answer_of "$release")"
  start
  run_is '.run_attempt = 2'
  same "a candidate of an older attempt" "1 wrong_attempt" "$(answer_of "$release")"
}

changed() { # title, expected code, change
  start
  candidate 7 "$3"
  artifact 7
  same "candidate.json: $1" "1 $2" "$(answer_of "$release")"
}

test_artifact() {
  start
  artifact 7 '.expired = true'
  same "an artifact that GitHub deleted" "1 artifact_too_old" "$(answer_of "$release")"
  artifact 7 '.expires_at = "1970-01-01T00:00:00Z"'
  same "an artifact at the end of its time" "1 artifact_too_old" "$(answer_of "$release")"
  artifact 7 '.name = "candidate-TEST"'
  same "an artifact with another name" "1 no_candidate" "$(answer_of "$release")"
  artifact 7 ".digest = \"$(digest 0)\""
  same "a changed download" "1 candidate_changed" "$(answer_of "$release")"
  artifact 7 '.digest = null'
  same "a download without a hash" "1 candidate_changed" "$(answer_of "$release")"
  artifact 7 '.size_in_bytes = 1048577'
  same "an artifact that is too big" "1 candidate_invalid" "$(answer_of "$release")"
  { cat "$work/candidate.json" && head -c 1048576 /dev/zero | tr '\0' ' '; } >"$work/big"
  mkdir -p "$work/other"
  mv "$work/big" "$work/other/candidate.json"
  artifact 7 . "$work/other/candidate.json"
  same "a small ZIP file with a big candidate.json" "1 candidate_invalid" "$(answer_of "$release")"
  echo TEST >"$work/other/TEST.sh"
  artifact 7 . "$work/candidate.json" "$work/other/TEST.sh"
  same "one more file in the ZIP file" "1 candidate_invalid" "$(answer_of "$release")"
  artifact 7 . "$work/other/TEST.sh"
  same "no candidate.json in the ZIP file" "1 candidate_invalid" "$(answer_of "$release")"
  changed "another commit" wrong_commit ".commit = \"$product\""
  changed "another run" wrong_run '.run = 8'
  changed "another attempt" wrong_attempt '.attempt = 2'
  changed "an unknown version" candidate_invalid '.candidateVersion = 2'
  changed "a check that is not green" candidate_invalid '.checks.scan = "TEST"'
  changed "a missing check" candidate_invalid 'del(.checks.stack)'
  changed "a missing image" candidate_invalid 'del(.images[0])'
  changed "one more image" candidate_invalid '.images += [.images[0] | .name = "test-c"]'
  changed "an image two times" candidate_invalid '.images += [.images[0]]'
  changed "a tag instead of a digest" candidate_invalid '.images[0].digest = "TEST"'
  changed "a second line after a digest" candidate_invalid '.images[0].digest += "\n"'
  changed "a base with a second line in its name" candidate_invalid '.bases[0].name += "\nimage"'
  changed "an unknown field" candidate_invalid '.TEST = 1'
  changed "a list" candidate_invalid '[.]'
  changed "two objects" candidate_invalid '., .'
}

test_no_answer() {
  start
  echo '{"message": "TEST"}' >"$answers/runs.$image"
  same "GitHub gives no runs" "2 not_readable" "$(answer_of "$release")"
  start
  echo '{"message": "TEST"}' >"$answers/artifacts.$image"
  same "GitHub gives no artifacts" "2 not_readable" "$(answer_of "$release")"
  : >"$answers/artifacts.$image"
  same "an empty answer" "2 not_readable" "$(answer_of "$release")"
  start
  rm "$answers/run.7"
  same "GitHub does not give the run" "2 not_readable" "$(answer_of "$release")"
  start
  rm "$answers/zip.70"
  same "GitHub does not give the download" "2 not_readable" "$(answer_of "$release")"
  rm "$answers/artifacts.$image"
  echo '{"message": "TEST"}' >"$answers/by-hand"
  same "GitHub does not give the starts by hand" "2 not_readable" "$(answer_of "$release")"
}

# Name of the test, title of the case in it that must turn red, script, sed command
plant() { fault_later "$2" find_fault "$@"; }

find_fault() { # as for "plant"
  local copy out code=0
  copy=$(mktemp -d "$work/copy.XXXXXX")
  cp "$scripts/find-candidate.sh" "$scripts/trusted-runs.sh" "$scripts/image-names.sh" "$copy"
  sed "$4" "$scripts/$3" >"$copy/new"
  if cmp -s "$copy/new" "$copy/$3"; then
    echo "the sed command changed nothing in $3"
    return
  fi
  cat "$copy/new" >"$copy/$3" # keeps the file mode
  out=$(SCRIPTS=$copy "$self" "$1" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $2" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

# A planted fault needs only the test of its case.
wanted() { [[ -z $only || $only == "$1" ]]; }
only=${1:-}
if wanted walk; then test_walk; fi
if wanted runs; then test_runs; fi
if wanted second_run; then test_second_run; fi
if wanted artifact; then test_artifact; fi
if wanted no_answer; then test_no_answer; fi
if [[ -z ${SCRIPTS:-} ]]; then
  main=find-candidate.sh
  plant walk "a release commit finds the digests of its parent" "$main" 's/if is_image_input "$path"/if true/'
  plant walk "a changed product file finds none" "$main" 's/if is_image_input "$path"/if false/'
  plant walk "a changed Markdown file inside a module finds none" "$main" 's/$1 == \*\/\* || //'
  plant walk "a commit of a fork" "$main" '/|| stop not_on_master$/d'
  plant walk "a commit of a merged branch was never master" "$main" 's/rev-list --first-parent refs/rev-list refs/'
  plant walk "a short commit ID" "$main" 's/{64}$ \]\] || stop bad/* ]] || stop bad/'
  plant walk "99 commits with documents are not too many" "$main" 's/^max_steps=100/max_steps=99/'
  plant walk "100 commits with documents are too many" "$main" 's/^max_steps=100/max_steps=101/'
  plant walk "a planted replacement of a commit changes nothing" "$main" '/^export GIT_NO_REPLACE_OBJECTS/d'
  plant walk "a folder with a part of the history" "$main" '/--is-shallow-repository/d'
  plant walk "a tag with the name origin/master is not master" "$main" 's/refs\/remotes\/origin/origin/'
  plant runs "a run of a fork with a branch master is no proof" trusted-runs.sh '/"head repository"/d'
  plant runs "another workflow with the same name is no proof" trusted-runs.sh 's/select(.path != $path)/empty/'
  plant runs "a run of a pull request is no proof" trusted-runs.sh '/| "event")/d'
  plant runs "a run of another branch is no proof" trusted-runs.sh '/| "branch")/d'
  plant runs "a cancelled run with an artifact" "$main" 's/^      cancelled) .*/      cancelled) read_candidate "$id" "$bytes" "$hash" "$run" "$attempt" ;;/'
  plant runs "a cancelled run" "$main" 's/^  cancelled) .*/  cancelled) ;;/'
  plant runs "a red run with an artifact" "$main" 's/^      success)$/      success | failure)/'
  plant runs "a red run" "$main" 's/^  "" | success) ;;/  "" | success | failure) ;;/'
  plant runs "a run without an end" "$main" '/^! grep -qx waiting/d; s/^      waiting) .*/      waiting) ;;/'
  plant runs "a run that starts again after the first question" "$main" 's/^      waiting) .*/      waiting) ;;/'
  plant runs "a run of the push of another commit" "$main" '/|| stop wrong_commit$/d'
  plant second_run "two green runs of one commit" "$main" '/|| stop two_candidates$/d'
  plant second_run "a start by hand after a cancelled run" "$main" 's/$event == workflow_dispatch || //'
  plant second_run "a start by hand without an end" "$main" '/by-hand.own" || stop build_runs$/d'
  plant second_run "a start by hand for another commit" "$main" 's/if .commit != $commit/if false/'
  plant artifact "candidate.json: another run" "$main" 's/elif .run != $run/elif false/'
  plant second_run "a candidate of an older attempt" "$main" 's/elif .attempt != $attempt/elif false/'
  plant artifact "an artifact that GitHub deleted" "$main" 's/.expired == false and //'
  plant artifact "an artifact at the end of its time" "$main" 's/ and .expires_at > $now//'
  plant artifact "an artifact with another name" "$main" '/select(.name == $name)/d'
  plant artifact "a changed download" "$main" '/|| stop candidate_changed$/d'
  plant artifact "an artifact that is too big" "$main" '/$2 -le $max_bytes/d'
  plant artifact "a small ZIP file with a big candidate.json" "$main" 's/head -c $((max_bytes + 1))/cat/; /wc -c/d'
  plant artifact "one more file in the ZIP file" "$main" '/unzip -Z1/d'
  plant artifact "candidate.json: a check that is not green" "$main" 's/and .checks == {.*}/and true/'
  plant artifact "candidate.json: a missing image" "$main" '/and (\[.images\[\].name\]/d'
  plant artifact "candidate.json: a tag instead of a digest" "$main" 's/def digest: .*/def digest: true;/'
  plant artifact "candidate.json: a second line after a digest" "$main" 's/\\\\z/$/'
  plant artifact "candidate.json: an unknown field" "$main" 's/^      fields(\["attempt".*/      true/'
  plant no_answer "GitHub does not give the download" "$main" 's/2>\/dev\/null || stop not_readable$/2>\/dev\/null || true/'
  plant no_answer "an empty answer" "$main" 's/if length == 0 then error/if false then error/'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
