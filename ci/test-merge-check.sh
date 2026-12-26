#!/usr/bin/env bash
# Tests ci/trusted-runs.sh and ci/merge-check.sh without GitHub: a small program stands for gh and
# gives TEST- answers. Needs bash and jq. Then each planted fault in a copy of the scripts must turn
# the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$1".
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
scripts=${SCRIPTS:-$(dirname "$self")}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
commit=$(printf '1%.0s' {1..64})
other=$(printf '2%.0s' {1..64})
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

mkdir -p "$work/bin" "$work/tree/ci" "$work/tree/.github/workflows"
cp "$scripts/trusted-runs.sh" "$scripts/merge-check.sh" "$work/tree/ci"
# Most cases have their own list. The last ones take the real one.
printf '%s gate | %s.yml | %s | TEST\n' ci ci master security security master images images - >"$work/tree/ci/required-checks"
touch "$work/tree/.github/workflows/"{ci,security}.yml
# Answer number n of the list is the file runs.n. After the last one it stays the same.
cat >"$work/bin/gh" <<'GH'
#!/usr/bin/env bash
address=${*: -1}
case $address in
  repos/artyomsv/scrivener/actions/runs\?head_sha=*)
    count=$(($(cat "$TEST_ANSWERS/calls") + 1))
    echo "$count" >"$TEST_ANSWERS/calls"
    while [[ ! -f $TEST_ANSWERS/runs.$count ]]; do count=$((count - 1)); done
    [[ -s $TEST_ANSWERS/runs.$count ]] && cat "$TEST_ANSWERS/runs.$count"
    ;;
  repos/artyomsv/scrivener/actions/runs/*/jobs\?*)
    run=${address#*/runs/}
    cat "$TEST_ANSWERS/jobs.${run%%/*}"
    ;;
  *) exit 1 ;;
esac
GH
printf '#!/usr/bin/env bash\necho "$1" >>"$TEST_ANSWERS/sleeps"\n' >"$work/bin/sleep"
chmod +x "$work/bin/"*

# A green run of our master. The last argument changes it, for example '.event = "schedule"'.
run() { # number, workflow, change
  jq --null-input --compact-output --argjson id "$1" --arg path ".github/workflows/$2" --arg commit "$commit" '
    {id: $id, path: $path, event: "push", head_branch: "master", head_sha: $commit, run_attempt: 1,
      status: "completed", conclusion: "success", created_at: "1970-01-01T00:00:00Z",
      repository: {full_name: "artyomsv/scrivener"}, head_repository: {full_name: "artyomsv/scrivener"}}
    | '"${3:-.}"
}
list() { # run...
  printf '%s\n' "$@" | jq --slurp --compact-output '{total_count: length, workflow_runs: .}'
}

trusted() { # options and workflow, answer. The numbers of the runs, or "exit <code>"
  local out code=0
  # shellcheck disable=SC2086 # The options are split on purpose.
  out=$("$scripts/trusted-runs.sh" $1 <<<"$2" 2>/dev/null) || code=$?
  if [[ $code -eq 0 ]]; then awk 'NF { print $1, $2 }' <<<"$out" | paste -sd ' ' -; else echo "exit $code"; fi
}
refused() { # title, change
  same "$1 is no proof" "" "$(trusted ci.yml "$(list "$(run 1 ci.yml "$2")")")"
}

test_trusted_runs() {
  local good
  good=$(run 1 ci.yml)
  same "a green push run of our master is a proof" "success 1" "$(trusted ci.yml "$(list "$good")")"
  same "one run instead of a list" "success 1" "$(trusted ci.yml "$good")"
  same "all parts of the answer are printed" \
    "success 1 1 push $commit 1970-01-01T00:00:00Z" "$("$scripts/trusted-runs.sh" ci.yml <<<"$good" | tr -d '\r')"
  same "a run by the clock and by hand are proofs" "success 2 success 1" \
    "$(trusted ci.yml "$(list "$(run 1 ci.yml '.event = "schedule"')" "$(run 2 ci.yml '.event = "workflow_dispatch"')")")"
  refused "a fork with a branch master" '.head_repository.full_name = "TEST/scrivener"'
  refused "a fork that is deleted" '.head_repository = null'
  refused "a run in another repository" '.repository.full_name = "TEST/scrivener"'
  refused "another workflow" '.path = ".github/workflows/TEST-ci.yml"'
  refused "a workflow in another folder" '.path = "TEST/.github/workflows/ci.yml"'
  refused "another branch" '.head_branch = "TEST-branch"'
  refused "a pull request" '.event = "pull_request"'
  refused "another event" '.event = "pull_request_target"'
  refused "a red run" '.conclusion = "failure"'
  refused "a skipped run" '.conclusion = "skipped"'
  refused "a run without an end" '.status = "in_progress" | .conclusion = null'
  refused "a commit with 40 characters" '.head_sha = .head_sha[0:40]'
  refused "a time in another form" '.created_at = "TEST"'
  same "a proof is found between the others" "success 2" \
    "$(trusted ci.yml "$(list "$(run 1 ci.yml '.event = "pull_request"')" "$(run 2 ci.yml)" "$(run 3 security.yml)")")"
  same "two pages of an answer" "success 2 success 1" "$(trusted ci.yml "$(list "$good")$(list "$(run 2 ci.yml)")")"
  same "the newest run is the first" "success 1 success 2" \
    "$(trusted ci.yml "$(list "$good" "$(run 2 ci.yml '.created_at = "1969-12-31T00:00:00Z"')")" | tr -d '\r')"
  same "all results" "waiting 2 failure 1" "$(trusted "--all-results ci.yml" \
    "$(list "$(run 1 ci.yml '.conclusion = "failure"')" "$(run 2 ci.yml '.status = "queued" | .conclusion = null')")")"
  same "all results, but not of a fork" "" \
    "$(trusted "--all-results ci.yml" "$(run 1 ci.yml '.head_repository.full_name = "TEST/scrivener"')")"
  same "a pull request of our own branch" "success 1" "$(trusted "--pull-request ci.yml" \
    "$(run 1 ci.yml '.event = "pull_request" | .head_branch = "TEST-branch"')")"
  same "a pull request of a fork" "" "$(trusted "--pull-request ci.yml" \
    "$(run 1 ci.yml '.event = "pull_request" | .head_repository.full_name = "TEST/scrivener"')")"
  same "no text of a stranger in a message" "trusted-runs: no proof: run 1, wrong branch, event" \
    "$("$scripts/trusted-runs.sh" ci.yml <<<"$(run 1 ci.yml '.head_branch = "TEST-text" | .event = "TEST-text"')" 2>&1)"
  same "no run" "" "$(trusted ci.yml "$(list)")"
  same "no answer" "exit 2" "$(trusted ci.yml "")"
  same "an answer with an error" "exit 2" "$(trusted ci.yml '{"message": "TEST"}')"
  same "a broken answer" "exit 2" "$(trusted ci.yml '{"workflow_runs": [')"
  same "a path instead of a workflow" "exit 2" "$(trusted ../ci.yml "$good")"
  same "no workflow" "exit 2" "$(trusted "" "$good")"
  same "an unknown option" "exit 2" "$(trusted "--TEST ci.yml" "$good")"
}

jobs() { # number of the run, name, result
  jq --null-input --arg name "$2" --arg result "$3" \
    '{jobs: [{name: "TEST-other", conclusion: "success"}, {name: $name, conclusion: $result}]}' >"$answers/jobs.$1"
}
# Starts merge-check.sh with the lists of runs that "answer" wrote. Prints the exit code and the last
# line of the report for each gate.
merge() { # arguments...
  local out code=0
  echo 0 >"$answers/calls"
  : >"$answers/sleeps"
  out=$(PATH="$work/bin:$PATH" TEST_ANSWERS=$answers "$work/tree/ci/merge-check.sh" "$@" 2>/dev/null) || code=$?
  echo "exit $code$(awk '{ sub(/: .*/, ""); printf ", %s %s", $1, $2 }' <<<"$out" | sed 's/, *$//')"
}
answer() { # number of the call, run...
  list "${@:2}" >"$answers/runs.$1"
}
start() { # Both gates are green
  answers=$work/answers
  rm -rf "$answers"
  mkdir "$answers"
  ci=$(run 1 ci.yml)
  security=$(run 2 security.yml)
  jobs 1 "ci gate" success
  jobs 2 "security gate" success
  answer 1 "$ci" "$security"
}

test_merge_check() {
  local answers ci security green="exit 0, ok ci, ok security" waiting='.status = "in_progress" | .conclusion = null'
  start
  same "both gates are green" "$green" "$(merge "$commit")"
  answer 1 "$ci" "$(run 2 security.yml '.conclusion = "failure"')"
  same "one gate is red" "exit 1, ok ci, RED security" "$(merge "$commit")"
  answer 1 "$ci"
  same "one gate is missing" "exit 1, ok ci, RED security" "$(merge "$commit")"
  answer 1
  same "no run at all" "exit 1, RED ci, RED security" "$(merge "$commit")"
  answer 1 "$ci" "$(run 2 security.yml '.head_repository.full_name = "TEST/scrivener"')"
  same "the gate of a fork with a branch master" "exit 1, ok ci, RED security" "$(merge "$commit")"
  jobs 3 "ci gate" success
  answer 1 "$security" "$(run 3 TEST-planted.yml)"
  same "a job with the same name in another workflow" "exit 1, RED ci, ok security" "$(merge "$commit")"
  answer 1 "$ci" "$(run 2 security.yml '.head_branch = "TEST-branch"')"
  same "a run of another branch" "exit 1, ok ci, RED security" "$(merge "$commit")"
  answer 1 "$ci" "$(run 2 security.yml ".head_sha = \"$other\"")"
  same "a run of another commit" "exit 1, ok ci, RED security" "$(merge "$commit")"
  answer 1 "$ci" "$(run 2 security.yml '.event = "workflow_dispatch"')"
  same "a start by hand does not name its commit" "exit 1, ok ci, RED security" "$(merge "$commit")"
  answer 1 "$ci" "$security" "$(run 3 security.yml '.event = "schedule" | .conclusion = "failure" | .created_at = "1970-01-02T00:00:00Z"')"
  same "a newer red run counts more than an old green one" "exit 1, ok ci, RED security" "$(merge "$commit")"
  start
  jobs 2 "security gate" skipped
  same "a green run with a skipped gate" "exit 1, ok ci, RED security" "$(merge "$commit")"
  jobs 2 "TEST-gate" success
  same "a green run without the gate" "exit 1, ok ci, RED security" "$(merge "$commit")"
  rm "$answers/jobs.2"
  same "GitHub does not give the jobs" "exit 2" "$(merge "$commit")"
  start
  : >"$answers/runs.1"
  same "GitHub does not answer" "exit 2" "$(merge "$commit")"
  same "a short commit ID is refused" "exit 2" "$(merge "${commit:0:12}")"
  same "no commit is refused" "exit 2" "$(merge)"

  start
  answer 1 "$ci" "$(run 2 security.yml "$waiting")"
  same "without --wait an open gate is red" "exit 1, ok ci, RED security" "$(merge "$commit")"
  answer 2 "$ci"
  : >"$answers/runs.3"
  answer 4 "$ci" "$security"
  same "--wait: the gate ends later" "$green, 3 pauses" \
    "$(merge --wait 5 "$commit"), $(wc -l <"$answers/sleeps" | tr -d ' ') pauses"
  answer 4 "$ci" "$(run 2 security.yml "$waiting")"
  same "--wait: the time ends" "exit 1, ok ci, RED security, 10 pauses" \
    "$(merge --wait 5 "$commit"), $(wc -l <"$answers/sleeps" | tr -d ' ') pauses"
  start
  answer 1 "$(run 1 ci.yml "$waiting")" "$(run 2 security.yml '.conclusion = "failure"')"
  same "--wait: a red gate ends the wait" "exit 1, RED ci, RED security, 0 pauses" \
    "$(merge --wait 5 "$commit"), $(wc -l <"$answers/sleeps" | tr -d ' ') pauses"
  same "--wait needs a time" "exit 2" "$(merge --wait "$commit")"

  start
  same "a run of master says nothing about a pull request" "exit 1, RED ci, RED security" "$(merge --pull-request "$commit")"
  answer 1 "$(run 1 ci.yml '.event = "pull_request" | .head_branch = "TEST-branch"')" \
    "$(run 2 security.yml '.event = "pull_request" | .head_branch = "TEST-branch"')"
  same "a pull request, and a workflow that does not exist yet" "$green" "$(merge --pull-request "$commit")"
  same "a run of a pull request says nothing about master" "exit 1, RED ci, RED security" "$(merge "$commit")"
  touch "$work/tree/.github/workflows/images.yml"
  same "a pull request needs each check" "exit 1, ok ci, ok security, RED images" "$(merge --pull-request "$commit")"
  rm "$work/tree/.github/workflows/images.yml"

  start
  cp "$scripts/required-checks" "$work/tree/ci"
  same "the real list: a commit on master needs images gate" "exit 1, ok ci, ok security, RED images" "$(merge "$commit")"
  jobs 3 "images gate" success
  answer 1 "$ci" "$security" "$(run 3 images.yml)"
  same "the real list: cluster gate does not run on master" "$green, ok images" "$(merge "$commit")"
  answer 1 "$ci" "$security" "$(run 3 images.yml '.conclusion = "failure"')"
  same "the real list: images gate is red on master" "exit 1, ok ci, ok security, RED images" "$(merge "$commit")"
  touch "$work/tree/.github/workflows/"{images,cluster}.yml
  same "the real list: a pull request needs all four" "exit 1, RED ci, RED security, RED images, RED cluster" \
    "$(merge --pull-request "$commit")"
}

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, script, sed command

find_fault() { # as for "plant"
  local copy out code=0
  copy=$(mktemp -d "$work/copy.XXXXXX")
  cp "$scripts/trusted-runs.sh" "$scripts/merge-check.sh" "$scripts/required-checks" "$copy"
  sed "$3" "$scripts/$2" >"$copy/new"
  if cmp -s "$copy/new" "$copy/$2"; then
    echo "the sed command changed nothing in $2"
    return
  fi
  cat "$copy/new" >"$copy/$2" # keeps the file mode
  out=$(SCRIPTS=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

test_trusted_runs
test_merge_check
if [[ -z ${SCRIPTS:-} ]]; then
  plant "a fork with a branch master is no proof" trusted-runs.sh '/"head repository"/d'
  plant "a run in another repository is no proof" trusted-runs.sh '/(select(.repository/d'
  plant "another workflow is no proof" trusted-runs.sh 's/select(.path != $path)/empty/'
  plant "another branch is no proof" trusted-runs.sh '/| "branch")/d'
  plant "a pull request is no proof" trusted-runs.sh '/| "event")/d'
  plant "a red run is no proof" trusted-runs.sh 's/$results != null and/false and/'
  plant "a commit with 40 characters is no proof" trusted-runs.sh '/| "commit")/d'
  plant "the newest run is the first" trusted-runs.sh 's/ | reverse\[\]/ | .[]/'
  plant "the gate of a fork with a branch master" trusted-runs.sh '/"head repository"/d'
  plant "a job with the same name in another workflow" trusted-runs.sh 's/select(.path != $path)/empty/'
  plant "one gate is red" merge-check.sh 's/^        code=1$/        true/'
  plant "one gate is missing" merge-check.sh 's/|| code=3$/|| true/'
  plant "a run of another commit" merge-check.sh 's/$5 == commit && //'
  plant "a start by hand does not name its commit" merge-check.sh 's/ && $4 != "workflow_dispatch"//'
  plant "a green run with a skipped gate" merge-check.sh 's/.conclusion == "success"/true/'
  plant "--wait: a red gate ends the wait" merge-check.sh 's/$code -ge 2 ]] || break/$code -ge 1 ]] || break/'
  plant "--wait: the gate ends later" merge-check.sh 's/^tries=.*/tries=1/'
  plant "the real list: a commit on master needs images gate" required-checks '/^images gate/s/ master / - /'
  plant "the real list: cluster gate does not run on master" required-checks '/^cluster gate/s/ - / master /'
  plant "the real list: a pull request needs all four" required-checks '/^cluster gate/d'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
