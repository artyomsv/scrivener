#!/usr/bin/env bash
# Finds the tested images that belong to a commit on master (part 11, section 9.3).
#
#   ci/find-candidate.sh <commit>
#
# It goes back along master while a commit changes only paths of ci/no-image-input. The first commit
# with an image input is the image commit. Only this one counts: an older candidate has no change of it.
# Its candidate must come from a run of images.yml that ci/trusted-runs.sh accepts.
#
# Prints the candidate, one line each:
#
#   commit <image commit>
#   run <run> <attempt>
#   image <name> <digest>
#   base <name> <digest>
#
# or one fixed code, with a sentence on stderr. All codes are in part 11, section 9.3.
# Exit code 0: found. 1: there is no candidate. 2: wrong call, or something cannot be read. 3: a build
# still runs, so ask again later.
#
# Needs the whole history of master as origin/master, and gh with "actions: read", git, jq and unzip.
# An answer or a download is only read as data. No text of it is printed before its form is checked.
set -euo pipefail

actions=repos/artyomsv/scrivener/actions
workflow=images.yml
# Commits that it looks at (T)
max_steps=100
# Of candidate.json, and of its ZIP file (T)
max_bytes=1048576
here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
unset GH_DEBUG # it would print the requests
export GIT_NO_REPLACE_OBJECTS=1
cd "$here/.."

stop() { # code
  local exit_code=1 text
  case $1 in
    bad_commit_id) exit_code=2 text="give one full commit ID with 64 characters" ;;
    not_readable) exit_code=2 text="git or GitHub gives no complete answer" ;;
    history_incomplete) exit_code=2 text="this folder has not the whole history of master" ;;
    build_runs) exit_code=3 text="a build that can make the candidate still runs" ;;
    not_on_master) text="this commit was never the newest one of master" ;;
    no_image_commit) text="no image input in the last $max_steps commits" ;;
    no_candidate) text="the image commit has no candidate; start its build by hand" ;;
    run_cancelled) text="the build of the image commit was cancelled; start it by hand" ;;
    run_failed) text="the build of the image commit is red" ;;
    foreign_run) text="only a run that is no proof has such an artifact" ;;
    artifact_too_old) text="GitHub keeps this candidate no longer; start the build by hand" ;;
    wrong_attempt) text="the candidate is of another attempt than the newest one of its run" ;;
    two_candidates) text="two green runs made a candidate; a person deletes one of the artifacts" ;;
    wrong_commit) text="the candidate names another commit than the image commit" ;;
    wrong_run) text="the candidate names another run than the one that holds it" ;;
    candidate_changed) text="the download has not the hash that GitHub names" ;;
    candidate_invalid) text="candidate.json has not the form of part 11, section 4.4" ;;
  esac
  echo "$1"
  echo "find-candidate: $text" >&2
  exit "$exit_code"
}

ask() { # name of the answer, address, options...
  gh api "${@:3}" "$actions/$2" >"$work/$1" 2>/dev/null || stop not_readable
}
# Our runs of an answer, the newest first: <result> <run> <attempt> <event> <commit> <time>
own_runs() { # name of the answer
  "$here/trusted-runs.sh" --all-results "$workflow" <"$work/$1" >"$work/$1.own" 2>/dev/null ||
    stop not_readable
}

# The list of the asked commit. A change of the list is itself an image input, so the walk stops there.
read_patterns() {
  local pattern
  git cat-file blob "$commit:ci/no-image-input" >"$work/list" 2>/dev/null || stop not_readable
  patterns=()
  while IFS= read -r pattern || [[ -n $pattern ]]; do
    pattern=${pattern%$'\r'}
    [[ -n $pattern && $pattern != "#"* ]] || continue
    [[ $pattern =~ ^(\*?\.)?[A-Za-z0-9][A-Za-z0-9._-]*/?$ ]] || stop not_readable
    patterns+=("$pattern")
  done <"$work/list"
}
is_image_input() { # path
  local pattern
  for pattern in "${patterns[@]}"; do
    case $pattern in
      */) [[ $1 != "$pattern"* ]] || return 1 ;;
      "*"*) [[ $1 == */* || $1 != *"${pattern#"*"}" ]] || return 1 ;;
      *) [[ $1 != "$pattern" ]] || return 1 ;;
    esac
  done
}

# Sets $image.
find_image_commit() {
  local -a commits paths
  local index path parent
  # One commit more, because the last one is compared with its parent.
  git rev-list --first-parent --max-count=$((max_steps + 1)) "$commit" >"$work/commits" || stop not_readable
  mapfile -t commits <"$work/commits"
  for ((index = 0; index < max_steps && index < ${#commits[@]}; index++)); do
    # The first commit of all has no parent and is compared with an empty folder.
    parent=${commits[index + 1]:-$(git hash-object -t tree --stdin </dev/null)}
    git diff-tree -r -z --name-only --no-renames "$parent" "${commits[index]}" >"$work/paths" ||
      stop not_readable
    mapfile -d '' -t paths <"$work/paths"
    for path in "${paths[@]}"; do
      if is_image_input "$path"; then
        image=${commits[index]}
        return
      fi
    done
  done
  stop no_image_commit
}

# Checks the content of one artifact and writes the lines of the result to the file "found".
read_candidate() { # artifact, bytes, hash, run, attempt
  local names answer
  [[ $2 -le $max_bytes ]] || stop candidate_invalid
  ask zip "artifacts/$1/zip"
  [[ sha256:$(sha256sum <"$work/zip" | cut -d ' ' -f 1) == "$3" ]] || stop candidate_changed
  # Nothing is unpacked into a folder, so a name in the ZIP file is never a path here.
  [[ $(unzip -Z1 "$work/zip" 2>/dev/null) == candidate.json ]] || stop candidate_invalid
  unzip -p "$work/zip" candidate.json 2>/dev/null | head -c $((max_bytes + 1)) >"$work/candidate" ||
    stop candidate_invalid
  [[ $(wc -c <"$work/candidate") -le $max_bytes ]] || stop candidate_invalid
  git cat-file blob "$image:deploy/images/docker-bake.hcl" >"$work/bake" 2>/dev/null || stop not_readable
  names=$("$here/image-names.sh" "$work/bake" 2>/dev/null) || stop not_readable
  jq --slurp --raw-output --arg names "$names" --arg commit "$image" --argjson run "$4" --argjson attempt "$5" '
    def text($form): type == "string" and test("\\A(?:" + $form + ")\\z");
    def commit_id: text("[0-9a-f]{64}");
    def digest: text("sha256:[0-9a-f]{64}");
    def number: type == "number" and . >= 1 and . == floor;
    def fields($wanted): type == "object" and keys == $wanted;
    def well_formed:
      fields(["attempt", "bases", "candidateVersion", "checks", "commit", "images", "run"])
      and .candidateVersion == 1
      and (.commit | commit_id) and (.run | number) and (.attempt | number)
      and ([.images, .bases] | all(type == "array"))
      and (.images | all(fields(["builtFrom", "digest", "name"]) and (.digest | digest) and (.builtFrom | commit_id)))
      and ([.images[].name] | sort) == ($names | split("\n") | map(rtrimstr("\r")) | sort)
      and (.bases | all(fields(["digest", "name"]) and (.digest | digest) and (.name | text("[a-z][a-z0-9-]*"))))
      and .checks == {scan: "passed", imageRules: "passed", stack: "passed", browser: "passed"};
    if length != 1 or (.[0] | well_formed | not) then "candidate_invalid"
    else .[0]
      | if .commit != $commit then "wrong_commit"
        elif .run != $run then "wrong_run"
        elif .attempt != $attempt then "wrong_attempt"
        else "commit \(.commit)", "run \(.run) \(.attempt)",
          (.images[] | "image \(.name) \(.digest)"), (.bases[] | "base \(.name) \(.digest)") end
    end' "$work/candidate" 2>/dev/null | tr -d '\r' >"$work/answer" || stop candidate_invalid
  answer=$(head -n 1 "$work/answer")
  case $answer in
    # A new attempt keeps the artifact of the one before. The right one can still come.
    wrong_attempt) seen[wrong_attempt]=yes ;;
    "commit "*)
      [[ ! -e $work/found ]] || stop two_candidates
      mv "$work/answer" "$work/found"
      ;;
    *) stop "$answer" ;;
  esac
}

# The name of an artifact holds the commit, so one question also finds the runs that a person started
# for an older commit. The name is no proof: each run is asked for.
read_artifacts() {
  local name=candidate-$image id run old bytes hash result attempt event head
  ask artifacts "artifacts?name=$name&per_page=100" --paginate
  jq --null-input --raw-output --arg name "$name" --arg now "$(date -u +%Y-%m-%dT%H:%M:%SZ)" '
    [inputs] | if length == 0 then error("no answer") else .[] end
    | if (.artifacts | type) == "array" then .artifacts[] else error("no list") end
    | select(.name == $name)
    | if [.id, .workflow_run.id, .size_in_bytes] | all(type == "number") then . else error("no number") end
    | (.digest | if type == "string" and test("\\Asha256:[0-9a-f]{64}\\z") then . else "none" end) as $hash
    | (if .expired == false and (.expires_at | type) == "string" and .expires_at > $now
        then "no" else "yes" end) as $old
    | "\(.id) \(.workflow_run.id) \($old) \(.size_in_bytes) \($hash)"' \
    "$work/artifacts" 2>/dev/null | tr -d '\r' >"$work/list" || stop not_readable
  while read -r id run old bytes hash <&3; do
    ask run "runs/$run"
    own_runs run
    result=""
    read -r result _ attempt event head _ <"$work/run.own" || true
    case $result in
      "") seen[foreign_run]=yes ;;
      waiting) stop build_runs ;;
      cancelled) seen[run_cancelled]=yes ;;
      success)
        # A start by hand belongs to the newest master. Then only the file names the commit.
        [[ $event == workflow_dispatch || $head == "$image" ]] || stop wrong_commit
        if [[ $old == yes ]]; then
          seen[artifact_too_old]=yes
        else
          read_candidate "$id" "$bytes" "$hash" "$run" "$attempt"
        fi
        ;;
      *) seen[run_failed]=yes ;;
    esac
  done 3<"$work/list"
}

[[ $# -eq 1 && $1 =~ ^[0-9a-f]{64}$ ]] || stop bad_commit_id
commit=$1
image=""
declare -A seen=()

[[ $(git rev-parse --is-shallow-repository) == false ]] || stop history_incomplete
git rev-list --first-parent refs/remotes/origin/master -- >"$work/master" 2>/dev/null || stop history_incomplete
# GitHub also serves commits of forks under the address of this repository.
grep -qxF "$commit" "$work/master" || stop not_on_master
read_patterns
find_image_commit

# First the runs of the push: one that ends after this answer has its artifact in the next one.
ask runs "workflows/$workflow/runs?head_sha=$image&per_page=100" --paginate
own_runs runs
awk -v commit="$image" '$5 == commit && $4 != "workflow_dispatch" { print $1 }' "$work/runs.own" >"$work/results"
! grep -qx waiting "$work/results" || stop build_runs
case $(head -n 1 "$work/results") in
  "" | success) ;;
  cancelled) seen[run_cancelled]=yes ;;
  *) seen[run_failed]=yes ;;
esac
read_artifacts
if [[ -e $work/found ]]; then
  cat "$work/found"
  exit 0
fi

# Nobody can see for which commit a start by hand works, so each one can be the right one.
ask by-hand "workflows/$workflow/runs?event=workflow_dispatch&branch=master&per_page=100"
own_runs by-hand
! grep -q '^waiting ' "$work/by-hand.own" || stop build_runs
for code in artifact_too_old wrong_attempt run_failed run_cancelled foreign_run; do
  [[ -z ${seen[$code]:-} ]] || stop "$code"
done
stop no_candidate
