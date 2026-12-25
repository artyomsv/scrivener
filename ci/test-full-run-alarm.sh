#!/usr/bin/env bash
# Tests ci/full-run-alarm.sh without GitHub: a small program stands for gh and keeps the issues in a
# file, so no real issue is opened. Then each planted fault in a copy of the script must turn the named
# case red. The planted faults run at the same time.
# shellcheck disable=SC2016 # Marks of Markdown and the sed commands of the planted faults.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(cd "$(dirname "$0")/.." && pwd)
scripts=${SCRIPTS:-$root/ci}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
one=$(printf '1%.0s' {1..64})
two=$(printf '2%.0s' {1..64})
three=$(printf '3%.0s' {1..64})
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

answers=$work/answers
mkdir "$work/bin" "$answers"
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
if [[ -f refuse && "$method $address" == "$(<refuse)" ]]; then exit 1; fi
case "$method $address" in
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

start() { # list of open issues
  rm -rf "$answers"
  mkdir "$answers"
  echo "${1:-[]}" >"$answers/issues"
}
areas() { # results of browser-full, stack-full and image-rescan
  printf '{"browser-full": "%s", "stack-full": "%s", "image-rescan": "%s"}' "$1" "$2" "$3"
}
full() { # run, commit, areas
  printf '{"commit": "%s", "run": %s, "attempt": 1, "areas": %s}' "$2" "$1" "$3"
}
needs() { # result of commit, result of result
  printf '{"commit": {"result": "%s", "outputs": {}}, "result": {"result": "%s", "outputs": {}}}' "$1" "$2"
}
alarm() { # run, attempt, typed commit, full-run.json, needs. Prints the exit code and what was sent
  local code=0
  : >"$answers/log"
  PATH="$work/bin:$PATH" TEST_ANSWERS=$answers RUN=$1 ATTEMPT=$2 TYPED=$3 FULL_RUN=$4 \
    "$scripts/full-run-alarm.sh" <<<"$5" >/dev/null 2>&1 || code=$?
  echo "exit $code$(sed 's/^/, /' "$answers/log" | tr -d '\n')"
}
green() { # run, commit, attempt
  alarm "$1" "${3:-1}" "" "$(full "$1" "$2" "$(areas success success success)")" "$(needs success success)"
}
red_run() { # run, commit, attempt
  alarm "$1" "${3:-1}" "" "$(full "$1" "$2" "$(areas failure success cancelled)")" "$(needs success failure)"
}
line() { # start of a line. Prints the lines of our issue that start with it
  jq --raw-output '.[] | select(.number == 7) | .body' "$answers/issues" | tr -d '\r' | grep -F -- "$1" || echo none
}
in_comment() { # Prints if the text is in the last comment
  if grep -qF -- "$1" "$answers/comment" 2>/dev/null; then echo yes; else echo no; fi
}
address() { # run, commit
  echo "[run $1](https://github.com/artyomsv/scrivener/actions/runs/$1), attempt 1, commit \`$2\`"
}
issues_open() { jq --raw-output '[.[] | select(.state != "closed")] | length' "$answers/issues" | tr -d '\r'; }

update="POST issues/7/comments, PATCH issues/7"

test_nights() {
  start
  same "a green night without an issue writes nothing" "exit 0" "$(green 10 "$one")"
  same "a red night opens one issue" "exit 0, POST issues" "$(red_run 11 "$one")"
  same "the issue names the red areas only" '- `browser-full`: failure- `image-rescan`: cancelled' \
    "$(line '- `' | tr -d '\n')"
  same "the title is fixed" "Full run is red" "$(jq --raw-output '.[0].title' "$answers/issues" | tr -d '\r')"
  same "the same run again writes nothing" "exit 0" "$(red_run 11 "$one")"
  same "a second red night gives one issue with one comment" "exit 0, $update 1" "$(red_run 12 "$two") $(issues_open)"
  same "the first red commit stays" "- First red run: $(address 11 "$one")" "$(line "- First red run")"
  same "the newest run is the second one" "- Newest run: $(address 12 "$two")" "$(line "- Newest run")"
  same "the comment has the areas and the run" "yes yes" "$(in_comment '- `browser-full`: failure') $(in_comment "$(address 12 "$two")")"
  same "an older run that is green now is not green again" "exit 0" "$(green 11 "$one" 2)"
  same "a green night says green again" "exit 0, $update yes" "$(green 13 "$three") $(in_comment "Green again: $(address 13 "$three")")"
  same "green again does not close the issue" 1 "$(issues_open)"
  same "the next green night is quiet" "exit 0" "$(green 14 "$three")"
  same "red after green uses the open issue" "exit 0, $update" "$(red_run 15 "$three")"
  same "red after green has a new first red commit" "- First red run: $(address 15 "$three")" "$(line "- First red run")"
  same "a run that was started again and is green ends the alarm" "exit 0, $update" "$(green 15 "$three" 2)"
  echo '[]' >"$answers/issues" # a person closed it
  same "after the close a red night opens a new issue" "exit 0, POST issues" "$(red_run 16 "$three")"
}

test_no_result() {
  start
  same "a run without a commit is red" "exit 0, POST issues" "$(alarm 20 1 "" "" "$(needs failure failure)")"
  same "the issue names the job commit" '- `commit`: failure' "$(line '- `')"
  same "a run without a commit has no commit in the issue" yes "$(line "- First red run" | grep -q ', no commit$' && echo yes)"
  same "a first run without a commit is read again" "exit 0, $update" "$(red_run 21 "$one")"
  same "the first red run stays without a commit" yes "$(line "- First red run: [run 20]" | grep -q ', no commit$' && echo yes)"
  start
  same "green areas with a red result are red" "exit 0, POST issues" \
    "$(alarm 22 1 "" "$(full 22 "$one" "$(areas success success success)")" "$(needs success failure)")"
  same "the issue names the job result" '- `result`: failure' "$(line '- `')"
  start
  same "a green result without full-run.json is not green" "exit 0, POST issues" "$(alarm 23 1 "" "" "$(needs success success)")"
  same "the issue says that the result is missing" '- `result`: missing' "$(line '- `')"
  start
  same "an area that was skipped is red" "exit 0, POST issues" \
    "$(alarm 24 1 "" "$(full 24 "$one" "$(areas success skipped success)")" "$(needs success failure)")"
  same "the issue names the area that was skipped" '- `stack-full`: skipped' "$(line '- `')"
}

test_typed() {
  start
  same "a typed text without a commit is no alarm" "exit 0" "$(alarm 30 1 TEST-typed "" "$(needs failure failure)")"
  same "a typed commit that is red is an alarm" "exit 0, POST issues" \
    "$(alarm 31 1 "$one" "$(full 31 "$one" "$(areas failure success success)")" "$(needs success failure)")"
  same "a typed commit that is green is not green again" "exit 0" \
    "$(alarm 32 1 "$one" "$(full 32 "$one" "$(areas success success success)")" "$(needs success success)")"
}

test_strangers() {
  local bad
  start '[{"number": 3, "title": "Full run is red", "user": {"login": "TEST-stranger"}, "body": "TEST-stranger"},
    {"number": 4, "title": "Full run is red", "user": {"login": "github-actions[bot]"}, "pull_request": {}}]'
  same "an issue of a stranger with our title is not used" "exit 0, POST issues" "$(red_run 40 "$one")"
  start
  bad=$(needs success failure)
  same "an area that nobody knows is refused" "exit 2" "$(alarm 41 1 "" "$(full 41 "$one" '{"TEST-area": "failure"}')" "$bad")"
  same "a result that is no word of GitHub is refused" "exit 2" \
    "$(alarm 41 1 "" "$(full 41 "$one" "$(areas TEST-word success success)")" "$bad")"
  same "a commit that is no full ID is refused" "exit 2" "$(alarm 41 1 "" "$(full 41 TEST "$(areas failure success success)")" "$bad")"
  same "the result of another run is refused" "exit 2" "$(alarm 41 1 "" "$(full 40 "$one" "$(areas failure success success)")" "$bad")"
  same "a result without areas is refused" "exit 2" "$(alarm 41 1 "" "$(full 41 "$one" '{}')" "$bad")"
  same "no job results are refused" "exit 2" "$(alarm 41 1 "" "" "")"
  same "a run that is no number is refused" "exit 2" "$(alarm TEST 1 "" "" "$bad")"
  # A person can change the text of our issue. No word of it is used again.
  start '[{"number": 7, "title": "Full run is red", "user": {"login": "github-actions[bot]"},
    "body": "- State: red\n- First red run: TEST-person"}]'
  same "a changed text in the issue is not used again" "exit 0, $update none" "$(red_run 42 "$one") $(line TEST-person)"
}

test_github() {
  start
  echo TEST >"$answers/issues"
  same "a broken list of issues opens nothing" "exit 2" "$(red_run 50 "$one")"
  start
  echo "POST issues" >"$answers/refuse"
  same "an issue that GitHub refuses is not done" "exit 2, POST issues" "$(red_run 51 "$one")"
  start
  red_run 52 "$one" >/dev/null
  echo "POST issues/7/comments" >"$answers/refuse"
  same "a comment that GitHub refuses changes no text" "exit 2, POST issues/7/comments" "$(red_run 53 "$one")"
  rm "$answers/refuse"
  same "after that the same run can write again" "exit 0, $update" "$(red_run 53 "$one")"
}

# An area that the script does not know would stop the alarm on the first night.
test_known() {
  local jobs
  jobs=$(awk '/^  [a-z]/ { job = $1 } job == "result:" && /^      - [a-z-]+$/ && $2 != "commit" { print $2 }' \
    "$root/.github/workflows/nightly.yml" | tr -d '\r' | LC_ALL=C sort)
  same "the script knows each area of nightly.yml" "$jobs" \
    "$(sed -n "s/^known='\(.*\)'\r\{0,1\}$/\1/p" "$scripts/full-run-alarm.sh" | jq --raw-output '.[]' | tr -d '\r' | LC_ALL=C sort)"
}

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, sed command

find_fault() { # as for "plant"
  local copy out code=0
  copy=$(mktemp -d "$work/copy.XXXXXX")
  cp "$scripts/full-run-alarm.sh" "$copy"
  sed "$2" "$scripts/full-run-alarm.sh" >"$copy/new"
  if cmp -s "$copy/new" "$copy/full-run-alarm.sh"; then
    echo "the sed command changed nothing"
    return
  fi
  cat "$copy/new" >"$copy/full-run-alarm.sh" # keeps the file mode
  out=$(SCRIPTS=$copy "$self" 2>&1) || code=$?
  # The second case shows that the copy still works.
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" && grep -qxF "ok   the title is fixed" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

test_nights
test_no_result
test_typed
test_strangers
test_github
test_known
if [[ -z ${SCRIPTS:-} ]]; then
  plant "a green night without an issue writes nothing" 's/^if \[\[ -z $areas && .*/if false; then true; fi/'
  plant "the issue names the red areas only" 's/select(.value != "success")/select(true)/'
  plant "the same run again writes nothing" 's/quiet "the issue already has this run"/true/'
  plant "a second red night gives one issue with one comment" 's/^if \[\[ -z $number \]\]/if true/'
  plant "the first red commit stays" 's/^if \[\[ -z $first_run || .*/if true; then/'
  plant "an older run that is green now is not green again" 's/quiet "the issue already has a newer run"/true/'
  plant "a green night says green again" 's/message="Green again/message="TEST/'
  plant "green again does not close the issue" 's/^send PATCH .*/& --arg state closed/'
  plant "the next green night is quiet" 's/ || $was_green == yes) \]\]/) ]]/'
  plant "red after green has a new first red commit" 's/^if \[\[ -z $first_run || .*/if [[ -z $first_run ]]; then/'
  plant "the first red run stays without a commit" 's/(no commit|commit/(TEST|commit/'
  plant "green areas with a red result are red" 's/$result != "success" or //'
  plant "a green result without full-run.json is not green" 's| or $full == null)$|)|'
  plant "the issue names the area that was skipped" 's/select(.value != "success")/select(IN(.value; "success", "skipped") | not)/'
  plant "a typed text without a commit is no alarm" 's/quiet "no commit for the typed text"/true/'
  plant "a typed commit that is green is not green again" 's/quiet "a typed commit is green, .*"/true/'
  plant "an issue of a stranger with our title is not used" 's/ and .user.login == $author//'
  plant "an area that nobody knows is refused" 's/error("an unknown area")/$full.areas/'
  plant "a result that is no word of GitHub is refused" 's/else error("no result") end/else . end/'
  plant "a commit that is no full ID is refused" 's/then error("no commit")/then {}/'
  plant "the result of another run is refused" 's/$full.run != $run/false/'
  plant "a comment that GitHub refuses changes no text" 's/ || fail "GitHub refused the text"/ || true/'
  plant "the script knows each area of nightly.yml" 's/^known=.*/known='"'"'["browser-full", "image-rescan", "stack-full", "TEST"]'"'"'/'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
