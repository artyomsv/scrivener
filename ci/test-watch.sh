#!/usr/bin/env bash
# Tests ci/watch.sh and ci/watch-issue.sh without GitHub: a small program stands for gh. It gives
# TEST- answers and keeps the issues in a file, so no real issue is opened. Then each planted fault in
# a copy of the scripts must turn the named case red. The planted faults run at the same time.
# shellcheck disable=SC2016 # Marks of Markdown and the sed commands of the planted faults.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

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

answers=$work/answers
tree=$work/tree
mkdir "$work/bin"
cat >"$work/bin/gh" <<'GH'
#!/usr/bin/env bash
set -euo pipefail
cd "$TEST_ANSWERS"
method=GET
body=""
address=""
shift # api
while [[ $# -gt 0 ]]; do
  case $1 in
    --method) method=$2 && shift ;;
    --input) body=$2 && shift ;;
    --paginate) ;;
    *) address=${1#repos/artyomsv/scrivener/} ;;
  esac
  shift
done
[[ $method == GET ]] || echo "$method $address" >>log
case "$method $address" in
  "GET actions/workflows?"*) cat workflows ;;
  "GET actions/workflows/"*"/runs?event=schedule"*) name=${address#*/*/} && cat "${name%%/*}.schedule" ;;
  "GET actions/workflows/"*"/runs?branch=master"*) name=${address#*/*/} && cat "${name%%/*}.master" ;;
  "GET actions/runs/"*"/jobs?"*) run=${address#*/*/} && cat "jobs.${run%%/*}" ;;
  "GET actions/cache/usage") cat cache ;;
  "GET actions/caches?ref=refs/heads/master&key=gradle-&"*) cat gradle ;;
  "GET issues?state=open"*) cat issues ;;
  "POST issues")
    jq --slurpfile old issues '$old[0] + [. + {number: 7, user: {login: "github-actions[bot]"}}]' "$body" >new
    mv new issues
    ;;
  "PATCH issues/"*)
    jq --slurpfile new "$body" --argjson number "${address#*/}" \
      'map(if .number == $number then . + $new[0] else . end)' issues >new
    mv new issues
    ;;
  "POST issues/"*"/comments") jq --raw-output .body "$body" >comment ;;
  *) exit 1 ;;
esac
GH
chmod +x "$work/bin/gh"

ago() { # hours. The form of GitHub
  date --utc --date "$1 hours ago" +%Y-%m-%dT%H:%M:%SZ
}
day() { # days from now
  date --utc --date "$1 days" +%F
}
# A green run of our master. It also holds texts that a stranger can choose.
run() { # number, workflow, hours ago, change
  jq --null-input --compact-output --argjson id "$1" --arg path ".github/workflows/$2" --arg commit "$commit" \
    --arg time "$(ago "$3")" '
    {id: $id, path: $path, event: "schedule", head_branch: "master", head_sha: $commit, run_attempt: 1,
      status: "completed", conclusion: "success", created_at: $time, name: "TEST-stranger",
      display_title: "TEST-stranger", actor: {login: "TEST-stranger"},
      head_commit: {message: "TEST-stranger", author: {name: "TEST-stranger"}},
      repository: {full_name: "artyomsv/scrivener"}, head_repository: {full_name: "artyomsv/scrivener"}}
    | '"${4:-.}"
}
list() { # file, run...
  local file=$1
  shift
  printf '%s\n' "$@" | jq --slurp '{total_count: length, workflow_runs: .}' >"$answers/$file"
}
workflows() { # change
  jq --null-input '{workflows: (["daily", "weekly", "push"] | map({path: ".github/workflows/\(.).yml",
    state: "active", name: "TEST-stranger"}))} | '"${1:-.}" >"$answers/workflows"
}
write() { # path, text
  mkdir -p "$(dirname "$tree/$1")"
  printf '%s\n' "$2" >"$tree/$1"
}
entry() { # days until the end, or a text
  local until=$1
  [[ ! $until =~ ^-?[0-9]+$ ]] || until=$(day "$until")
  printf -- '- id: TEST-ADVISORY-0000\n  where: TEST-folder\n  reason: TEST-reason\n  until: %s' "$until"
}
start() { # Nothing is wrong
  rm -rf "$answers" "$tree"
  mkdir "$answers"
  git init -q "$tree"
  write .github/workflows/daily.yml $'on:\n  schedule:\n    - cron: "1 2 * * *"'
  write .github/workflows/weekly.yml $'on:\n  push:\n  schedule:\n    - cron: "1 2 * * 1"'
  write .github/workflows/push.yml 'on: [push, pull_request]'
  write ci/exceptions/TEST.yaml '[]'
  workflows
  list daily.yml.schedule "$(run 1 daily.yml 47)"
  list daily.yml.master "$(run 1 daily.yml 47)"
  list weekly.yml.schedule "$(run 2 weekly.yml 191)"
  list weekly.yml.master "$(run 2 weekly.yml 191)"
  list push.yml.master
  echo '{"active_caches_size_in_bytes": 6999999999}' >"$answers/cache"
  echo '{"total_count": 1, "actions_caches": [{"key": "TEST-stranger"}]}' >"$answers/gradle"
  echo '[]' >"$answers/issues"
}

hours_old() { # hours. For "since", the form of Git
  echo "@$(date --utc --date "$1 hours ago" +%s) +0000"
}
save() { # Commits the files with the time "since", or 1970-01-01
  git -C "$tree" add -A 2>/dev/null
  GIT_AUTHOR_DATE="${since:-@0 +0000}" GIT_COMMITTER_DATE="${since:-@0 +0000}" git -C "$tree" \
    -c user.name=TEST -c user.email=test@test.invalid -c commit.gpgsign=false commit -q --allow-empty -m TEST
}
watch() { # Prints the exit code and the faults, and keeps the faults and the green workflows in files
  local code=0
  save
  PATH="$work/bin:$PATH" TEST_ANSWERS=$answers DOCVAULT_ROOT=$tree "$scripts/watch.sh" "$work/green" \
    >"$work/faults" 2>/dev/null || code=$?
  echo "exit $code$(sed 's/^/, /' "$work/faults" | tr -d '\n')"
}
issue() { # options... Prints the exit code and what was sent to GitHub
  local code=0
  : >"$answers/log"
  PATH="$work/bin:$PATH" TEST_ANSWERS=$answers "$scripts/watch-issue.sh" "$@" "$work/faults" "$work/green" >/dev/null 2>&1 || code=$?
  echo "exit $code$(sed 's/^/, /' "$answers/log" | tr -d '\n')"
}
comment() { # Prints if the text is in the last comment
  if grep -qF -- "$1" "$answers/comment"; then echo yes; else echo no; fi
}
shown() { # Prints if the text is in the issue that our workflow wrote
  local text
  text=$(jq --raw-output '.[] | select(.user.login == "github-actions[bot]") | .title, .body' "$answers/issues")
  if grep -qF -- "$1" <<<"$text"; then echo yes; else echo no; fi
}

never='`daily.yml` never started by its schedule, and its schedule exists for more than 48 hours'
red_run() { # number, hours ago, workflow; the text of the fault
  echo "\`${3:-daily.yml}\` is red in its last scheduled run $1 of $(ago "$2" | cut -c1-10), commit \`$commit\`"
}

test_schedules() {
  start
  same "nothing is wrong" "exit 0" "$(watch)"
  list daily.yml.schedule "$(run 1 daily.yml 49)"
  same "a daily workflow that did not start for 49 hours" \
    "exit 1, \`daily.yml\` did not start by its schedule for more than 48 hours. Last start: $(ago 49 | cut -c1-10)" "$(watch)"
  list daily.yml.schedule "$(run 1 daily.yml 49)" "$(run 3 daily.yml 1 '.event = "push"')"
  same "a start by a push does not count" "exit 1" "$(watch | cut -d, -f1)"
  list daily.yml.schedule "$(run 1 daily.yml 1 '.head_repository.full_name = "TEST/scrivener"')"
  same "a run in a fork does not count" "exit 1, $never" "$(watch)"
  list daily.yml.schedule
  same "a schedule that never started" "exit 1, $never" "$(watch)"
  start
  list weekly.yml.schedule "$(run 2 weekly.yml 193)"
  same "a weekly workflow that did not start for 8 days" "exit 1" "$(watch | cut -d, -f1)"
  start
  local mixed='exit 1, `daily.yml` has a daily and a weekly schedule. Nobody can see which one started a run: use two files'
  write .github/workflows/daily.yml $'on:\n  schedule:\n    - cron: "1 2 * * *"\n    - cron: "3 4 * * 1"'
  same "a daily and a weekly schedule in one file are refused" "$mixed" "$(watch)"
  write .github/workflows/daily.yml $'on:\n  schedule:\n    - cron: "3 4 * * 1"\n    - cron: "1 2 * * *"\n    - cron: "5 6 * * *"'
  same "a weekly and two daily schedules in one file are refused" "$mixed" "$(watch)"
  write .github/workflows/daily.yml $'on:\n  schedule:\n    - cron: "1 2 * * *"\n    - cron: "3 14 * * *"'
  same "two daily schedules in one file are permitted" "exit 0" "$(watch)"
  start
  write .github/workflows/TEST-new.yml $'on:\n  schedule:\n    - cron: "1 2 * * *"'
  same "a name of a workflow that is not permitted" "exit 2" "$(watch)"
  mv "$tree/.github/workflows/TEST-new.yml" "$tree/.github/workflows/new.yml"
  same "a workflow that GitHub does not know" "exit 1, \`new.yml\` is switched off, or GitHub does not know it" "$(watch)"
  start
  workflows '.workflows[1].state = "disabled_inactivity"'
  same "a workflow that is switched off" "exit 1, \`weekly.yml\` is switched off, or GitHub does not know it" "$(watch)"
  start
  write .github/workflows/daily.yml $'on:\n  schedule:\n    - cron: "1 2 3 * *"'
  same "a schedule that this check does not know" "exit 2" "$(watch)"
  start
  rm "$tree/.github/workflows/"{daily,weekly}.yml
  same "no schedule at all is a broken search" "exit 2" "$(watch)"
  start
  rm "$answers/daily.yml.schedule"
  same "GitHub does not answer" "exit 2" "$(watch)"
}

# The time of a schedule starts when it reaches master.
test_new_schedules() {
  local daily=$'on:\n  schedule:\n    - cron: "3 4 * * *"'
  start
  list daily.yml.schedule
  write .github/workflows/daily.yml 'on: push'
  save
  write .github/workflows/daily.yml "$daily"
  same "a new schedule in an old workflow has time for its first start" "exit 0" "$(since=$(hours_old 47) watch)"
  start
  list daily.yml.schedule
  save
  write .github/workflows/daily.yml "$daily"
  same "a new schedule without a start in its time" "exit 1, $never" "$(since=$(hours_old 49) watch)"
  start
  list daily.yml.schedule
  save
  write .github/workflows/daily.yml "$(<"$tree/.github/workflows/daily.yml")"$'\n# TEST'
  same "a change beside the schedule gives no new time" "exit 1, $never" "$(since=$(hours_old 1) watch)"
  start
  list daily.yml.schedule "$(run 1 daily.yml 49)"
  save
  write .github/workflows/daily.yml "$daily"
  same "a changed schedule has time for its next start" "exit 0" "$(since=$(hours_old 47) watch)"
  start
  save
  git -C "$tree" rev-parse HEAD >"$tree/.git/shallow"
  same "a history that is not complete" "exit 2" "$(watch)"
}

test_results() {
  start
  list daily.yml.schedule "$(run 5 daily.yml 1 '.conclusion = "failure"')" "$(run 1 daily.yml 25)"
  same "a red scheduled run" "exit 1, $(red_run 5 1)" "$(watch)"
  same "only the other workflow is green" '`weekly.yml`' "$(cut -d' ' -f1 "$work/green")"
  list daily.yml.schedule "$(run 5 daily.yml 1 '.conclusion = "timed_out"')"
  same "a scheduled run without time left is red" "exit 1, $(red_run 5 1)" "$(watch)"
  list daily.yml.schedule "$(run 6 daily.yml 0 '.status = "in_progress" | .conclusion = null')" \
    "$(run 5 daily.yml 1 '.conclusion = "failure"')"
  same "a run without an end does not hide a red one" "exit 1, $(red_run 5 1)" "$(watch)"
  list daily.yml.schedule "$(run 6 daily.yml 1 '.event = "push" | .conclusion = "failure"')" "$(run 5 daily.yml 2)"
  same "a red run of a push is no red scheduled run" "exit 0" "$(watch)"
  list daily.yml.schedule "$(run 6 daily.yml 1)" "$(run 5 daily.yml 25 '.conclusion = "failure"')"
  same "a green run after a red one" "exit 0" "$(watch)"
  # The real files: their night run is the second net for master, so somebody must hear that it is red.
  local name
  for name in ci images; do
    start
    cp "$(dirname "$self")/../.github/workflows/$name.yml" "$tree/.github/workflows/"
    workflows ".workflows += [{path: \".github/workflows/$name.yml\", state: \"active\", name: \"TEST-stranger\"}]"
    list "$name.yml.schedule" "$(run 5 "$name.yml" 1 '.conclusion = "failure"')"
    list "$name.yml.master"
    same "a red night of $name.yml" "exit 1, $(red_run 5 1 "$name.yml")" "$(watch)"
  done
}

test_starts() {
  local bad='.event = "push" | .conclusion = "startup_failure"' none='.event = "push" | .conclusion = "failure"'
  local text="exit 1, \`push.yml\` failed at its start three times in a row. Newest commit: \`$commit\`"
  start
  for number in 11 12 13; do echo '{"total_count": 0, "jobs": []}' >"$answers/jobs.$number"; done
  list push.yml.master "$(run 11 push.yml 1 "$bad")" "$(run 12 push.yml 2 "$bad | .head_sha = \"$other\"")" "$(run 13 push.yml 3 "$bad")"
  same "three faults at the start" "$text" "$(watch)"
  list push.yml.master "$(run 11 push.yml 1 "$none")" "$(run 12 push.yml 2 "$bad")" "$(run 13 push.yml 3 "$none")"
  same "a red run without a job is a fault at the start" "$text" "$(watch)"
  echo '{"total_count": 1, "jobs": [{}]}' >"$answers/jobs.13"
  same "a red run with a job is no fault at the start" "exit 0" "$(watch)"
  list push.yml.master "$(run 11 push.yml 1 "$bad")" "$(run 12 push.yml 2 "$bad")"
  same "two faults at the start" "exit 0" "$(watch)"
  list push.yml.master "$(run 11 push.yml 1 "$bad")" "$(run 12 push.yml 2 "$bad")" "$(run 14 push.yml 3 '.event = "push"')" "$(run 13 push.yml 4 "$bad")"
  same "a green run between the faults" "exit 0" "$(watch)"
  list push.yml.master "$(run 14 push.yml 0 '.event = "push" | .status = "queued" | .conclusion = null')" \
    "$(run 11 push.yml 1 "$bad")" "$(run 12 push.yml 2 "$bad")" "$(run 13 push.yml 3 "$bad")"
  same "a run without an end does not hide the faults" "$text" "$(watch)"
}

test_cache_and_entries() {
  start
  echo '{"active_caches_size_in_bytes": 7000000000}' >"$answers/cache"
  same "a cache of 7 GB" "exit 1, The cache of the repository has 7000 MB. The limit is 7000 MB" "$(watch)"
  echo '{"message": "TEST"}' >"$answers/cache"
  same "an answer without the size of the cache" "exit 2" "$(watch)"
  start
  echo '{"total_count": 0, "actions_caches": []}' >"$answers/gradle"
  same "master without a cache of Gradle" \
    'exit 1, `master` has no cache of Gradle, so each job loads all libraries again. The job java-fast saves it' "$(watch)"
  same "a missing cache of Gradle opens one issue" "exit 0, POST issues" "$(issue)"
  echo '{"message": "TEST"}' >"$answers/gradle"
  same "an answer without the number of caches" "exit 2" "$(watch)"
  start
  local entry='`ci/exceptions/TEST.yaml`: the entry `TEST-ADVISORY-0000` for `TEST-folder`'
  write ci/exceptions/TEST.yaml "$(entry 2)"
  same "an exception that ends in 2 days" "exit 1, $entry ends on $(day 2)" "$(watch)"
  write ci/exceptions/TEST.yaml "$(entry 3)"
  same "an exception that ends in 3 days" "exit 1, $entry ends on $(day 3)" "$(watch)"
  write ci/exceptions/TEST.yaml "$(entry 4)"
  same "an exception that ends in 4 days" "exit 0" "$(watch)"
  write ci/exceptions/TEST.yaml "$(entry -1)"
  same "an exception that ended" "exit 1, $entry ended on $(day -1)" "$(watch)"
  write ci/exceptions/TEST.yaml "$(entry TEST)"
  same "an exception without an end date" "exit 1, $entry has no end date" "$(watch)"
  write ci/exceptions/TEST.yaml "$(entry 2 | sed 's/TEST-ADVISORY-0000/"TEST <b>`"/')"
  same "a name with other characters is a number" \
    "exit 1, \`ci/exceptions/TEST.yaml\`: the entry number 1 for \`TEST-folder\` ends on $(day 2)" "$(watch)"
  write ci/exceptions/TEST.yaml "TEST: 1"
  same "a list that is no list" "exit 2" "$(watch)"
  write ci/exceptions/TEST.yaml "[]"
  write ui/quarantine.yaml "$(entry 1)"
  same "a test in quarantine" "exit 1, ${entry/ci\/exceptions\/TEST.yaml/ui/quarantine.yaml} ends on $(day 1)" "$(watch)"
  rm -r "$tree/ui" "$tree/ci"
  same "no list at all is a broken search" "exit 2" "$(watch)"
}

test_issue() {
  start
  watch >/dev/null
  same "nothing is wrong and no issue" "exit 0" "$(issue)"
  list daily.yml.schedule
  watch >/dev/null
  same "a fault opens one issue" "exit 0, POST issues" "$(issue)"
  same "the issue names the fault" yes "$(shown "- $never")"
  same "the issue names the day" yes "$(shown "Last look: $(day 0).")"
  jq 'map(.body |= (sub("Last look: [0-9-]+"; "Last look: 1970-01-01") | gsub("\n"; "\r\n")))' "$answers/issues" >"$work/old"
  cp "$work/old" "$answers/issues"
  same "the next day updates the issue" "exit 0, PATCH issues/7" "$(issue)"
  same "the next day is in the issue" yes "$(shown "Last look: $(day 0).")"
  write ci/exceptions/TEST.yaml "$(entry 2)"
  watch >/dev/null
  same "one more fault also gives a comment" "exit 0, POST issues/7/comments, PATCH issues/7" "$(issue)"
  same "both faults are in the issue" "yes yes" "$(shown "$never") $(shown "ends on $(day 2)")"
  start_issues=$(<"$answers/issues")
  start
  echo "$start_issues" >"$answers/issues"
  watch >/dev/null
  same "the last fault is gone" "exit 0, POST issues/7/comments, PATCH issues/7" "$(issue)"
  same "the comment says that no fault is left" "No fault is left. A person closes this issue." "$(tr -d '\r' <"$answers/comment")"
  same "the days after it are quiet" "exit 0" "$(issue)"
  same "the issue names no old fault" no "$(shown "$never")"
}

# The findings of ci/image-scan.sh foreign have an own issue.
test_foreign_issue() {
  local finding="HIGH in \`TEST-image 0.1\`: \`TEST-part 0.0.1+TEST: TEST-ADVISORY-0000, HIGH, fixed in 0.0.2\`"
  start
  : >"$work/green"
  echo "$finding" >"$work/faults"
  same "a finding in a foreign image opens one issue" "exit 0, POST issues" "$(issue --foreign-images)"
  same "it has its own title and the finding" "yes yes no" \
    "$(shown "Faults in foreign images") $(shown "- $finding") $(shown "Pipeline watch")"
  same "the issue names each image without its main program" yes "$(shown "not the main program: clamav.")"
  same "the same finding a week later gives no comment" "exit 0, PATCH issues/7" "$(issue --foreign-images)"
  echo "CRITICAL in $finding" >>"$work/faults"
  same "one more finding gives a comment" "exit 0, POST issues/7/comments, PATCH issues/7" "$(issue --foreign-images)"
  : >"$work/faults"
  same "the last finding is gone, and the issue stays open" "exit 0, POST issues/7/comments, PATCH issues/7" \
    "$(issue --foreign-images)"
}

# Red, red again, green
test_red_issue() {
  start
  list daily.yml.schedule "$(run 5 daily.yml 30 '.conclusion = "failure"')"
  watch >/dev/null
  same "a red run opens one issue" "exit 0, POST issues" "$(issue)"
  same "the issue names the red run" yes "$(shown "- $(red_run 5 30)")"
  list daily.yml.schedule "$(run 6 daily.yml 6 '.conclusion = "failure"')"
  write ci/exceptions/TEST.yaml "$(entry 2)"
  watch >/dev/null
  same "a second red run updates the issue" "exit 0, POST issues/7/comments, PATCH issues/7" "$(issue)"
  same "two red runs are not green again" no "$(comment "Green again:")"
  list daily.yml.schedule "$(run 8 daily.yml 1)"
  watch >/dev/null
  same "a green run updates the issue" "exit 0, POST issues/7/comments, PATCH issues/7" "$(issue)"
  same "the comment says green again" "yes yes" \
    "$(comment "Green again:") $(comment "- \`daily.yml\` is green in its last scheduled run 8 of $(ago 1 | cut -c1-10)")"
  same "a workflow that was not red is not green again" no "$(comment weekly.yml)"
  same "the other fault is still in the comment" yes "$(comment "ends on $(day 2)")"
  same "green again does not close the issue" null "$(jq '.[0].state' "$answers/issues" | tr -d '\r')"
  echo '`weekly.yml` <img src=TEST>' >"$work/green"
  same "a green line with other characters is refused" "exit 2" "$(issue)"
}

test_strangers() {
  start
  # All faults that come from an answer of GitHub, with texts of a stranger in each answer.
  list daily.yml.schedule "$(run 1 daily.yml 1 '.head_branch = "TEST-stranger"')" \
    "$(run 1 daily.yml 49 '.conclusion = "failure"')"
  local bad='.event = "push" | .conclusion = "startup_failure"'
  list push.yml.master "$(run 14 push.yml 0 "$bad | .head_sha = \"TEST-stranger\"")" "$(run 11 push.yml 1 "$bad")" \
    "$(run 12 push.yml 2 "$bad")" "$(run 13 push.yml 3 "$bad")"
  workflows '.workflows[1].state = "TEST-stranger"'
  jq --null-input '[{number: 3, title: "Pipeline watch", user: {login: "TEST-stranger"}, body: "TEST-stranger"},
    {number: 4, title: "Pipeline watch", user: {login: "github-actions[bot]"}, pull_request: {}}]' >"$answers/issues"
  same "four faults from the answers" 4 "$(watch >/dev/null && wc -l <"$work/faults" | tr -d ' ')"
  same "an issue of a stranger with our title is not used" "exit 0, POST issues" "$(issue)"
  same "a text of a stranger is not in the issue" "yes no" "$(shown "$commit") $(shown TEST-stranger)"
  echo '`daily.yml` <img src=TEST>' >"$work/faults"
  same "a line with other characters is refused" "exit 2" "$(issue)"
  echo TEST >"$answers/issues"
  echo "TEST" >"$work/faults"
  same "a broken list of issues opens nothing" "exit 2" "$(issue)"
}

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, script, sed command

find_fault() { # as for "plant"
  local copy out code=0
  copy=$(mktemp -d "$work/copy.XXXXXX")
  cp "$scripts"/{watch.sh,watch-issue.sh,trusted-runs.sh,load-tool.sh,tools.lock,image-programs} "$copy"
  sed "$3" "$scripts/$2" >"$copy/new"
  if cmp -s "$copy/new" "$copy/$2"; then
    echo "the sed command changed nothing in $2"
    return
  fi
  cat "$copy/new" >"$copy/$2" # keeps the file mode
  out=$(SCRIPTS=$copy "$self" 2>&1) || code=$?
  # The second case shows that the copy still works.
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" && grep -qxF "ok   nothing is wrong" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

# This test again, only with faults that nobody finds. It must be red and keep the order.
test_broken_faults() {
  local code=0 out
  out=$(BROKEN_FAULTS=yes "$self" 2>/dev/null) || code=$?
  same "a planted fault that is not found, or has no result, turns this test red" \
    "exit 1, ok   slow, FAIL silent, FAIL stopped, FAIL missed, FAIL no change, 5 cases, 4 red" \
    "exit $code$(sed -nE '/^(ok|FAIL|[0-9]+ cases)/s/^/, /p' <<<"$out" | sed 's/planted fault: //' | tr -d '\n')"
}
broken_faults() {
  fault_later slow sh -c 'sleep 2 && echo found'
  fault_later silent sh -c 'echo found && exit 1'
  fault_later stopped sh -c 'kill -9 $PPID'
  plant missed watch.sh '$s/$/ # TEST/'
  plant "no change" watch.sh 's/TEST-nowhere//'
}

# Never in a test of a copy: it would start itself again without an end.
if [[ -n ${BROKEN_FAULTS:-} && -z ${SCRIPTS:-} ]]; then
  broken_faults
  fault_results
  echo "$cases cases, $red red"
  [[ $red -eq 0 ]]
  exit
fi

test_schedules
test_new_schedules
test_results
test_starts
test_cache_and_entries
test_issue
test_foreign_issue
test_red_issue
test_strangers
if [[ -z ${SCRIPTS:-} ]]; then
  plant "a daily workflow that did not start for 49 hours" watch.sh 's/^daily_hours=.*/daily_hours=50/'
  plant "a weekly workflow that did not start for 8 days" watch.sh 's/^weekly_hours=.*/weekly_hours=194/'
  plant "a daily and a weekly schedule in one file are refused" watch.sh 's/; then now=mixed; fi/; then true; fi/'
  plant "a weekly and two daily schedules in one file are refused" watch.sh 's/^    hours=$now/    hours=${hours:-$now}/'
  plant "two daily schedules in one file are permitted" watch.sh 's/${hours:-$now} != "$now"/-n $hours/'
  plant "a start by a push does not count" watch.sh 's/$4 == "schedule" && //'
  plant "a new schedule in an old workflow has time for its first start" watch.sh 's/$since -gt $started/-n ""/'
  plant "a new schedule without a start in its time" watch.sh 's/^  echo "$since"/  date +%s/'
  plant "a change beside the schedule gives no new time" watch.sh "s/ -G'cron:'//"
  plant "a changed schedule has time for its next start" watch.sh 's/$since -gt $started/-z $last/'
  plant "a history that is not complete" watch.sh '/--is-shallow-repository/d'
  plant "a red scheduled run" watch.sh '/^      check_result /d'
  plant "a scheduled run without time left is red" watch.sh 's/$result == success/$result != failure/'
  plant "a run without an end does not hide a red one" watch.sh 's/ && $1 != "waiting"//'
  plant "a red run of a push is no red scheduled run" watch.sh 's/$4 == "schedule" && $1/$1/'
  plant "a red run opens one issue" watch.sh 's/^    found .* is red in .*/    true/'
  plant "the comment says green again" watch-issue.sh 's/^  if \[\[ -n $again \]\]/  if false/'
  plant "the issue names each image without its main program" watch-issue.sh 's/ about+=" Only .*/ :; fi/'
  plant "it has its own title and the finding" watch-issue.sh 's/^  title="Faults in .*/  title="Pipeline watch"/'
  plant "two red runs are not green again" watch.sh 's/^  if \[\[ $result == success \]\]; then/  echo "\\`$1\\` is green in TEST" >>"$green"\n&/'
  plant "a workflow that was not red is not green again" watch-issue.sh 's/if grep -qF -- "- .*; then again/if true; then again/'
  plant "green again does not close the issue" watch-issue.sh 's/^send PATCH .*/& --arg state closed/'
  plant "a green line with other characters is refused" watch-issue.sh 's/ "$1" "$green"; then fail/ "$1"; then fail/'
  plant "a workflow that is switched off" watch.sh 's/if .state == "active"/if true/'
  plant "two faults at the start" watch.sh 's/$count -eq 3/$count -eq 2/'
  plant "a red run with a job is no fault at the start" watch.sh 's/$jobs -eq 0/$jobs -ge 0/'
  plant "a cache of 7 GB" watch.sh 's/$size -ge $cache_limit/$size -gt $cache_limit/'
  plant "master without a cache of Gradle" watch.sh '/^check_gradle_cache$/d'
  plant "an exception that ends in 3 days" watch.sh 's/^warn_days=.*/warn_days=2/'
  plant "an exception that ends in 4 days" watch.sh 's/^warn_days=.*/warn_days=4/'
  plant "a test in quarantine" watch.sh "s| ':(glob)\*\*/quarantine.yaml'||"
  plant "a name with other characters is a number" watch.sh 's/ and test("^\[A-Za-z0-9 .*$/;/'
  plant "the next day updates the issue" watch-issue.sh 's/^if \[\[ -z $issue \]\]/if true/'
  plant "one more fault also gives a comment" watch-issue.sh 's/$points != "$before"/-z $points/'
  plant "the days after it are quiet" watch-issue.sh 's/-z $points && -z $before/-n ""/'
  plant "an issue of a stranger with our title is not used" watch-issue.sh 's/ and .user.login == $author//'
  plant "a text of a stranger is not in the issue" watch.sh \
    's/else "off" end/else .state end/; s/is switched off, or/is $state, or/'
  plant "a line with other characters is refused" watch-issue.sh '/^if grep -qvE/d'
  fault_results
  test_broken_faults
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
