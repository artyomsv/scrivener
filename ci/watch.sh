#!/usr/bin/env bash
# Looks at the other workflows for watch.yml (part 11, section 4.7), because a workflow that never
# starts cannot report that it is broken. Six checks:
#
#   ci/watch.sh [<file for the green workflows>]
#
#   1. each scheduled workflow started by its schedule in the last 48 hours, a weekly one in 8 days.
#      A new or changed schedule has the same time for its first start. A workflow with a daily and a
#      weekly schedule is a fault, because GitHub does not say which line started a run
#   2. no workflow failed at its start three times in a row on master
#   3. the cache of the repository is smaller than 7 GB
#   4. no entry of ci/exceptions/ or of a quarantine.yaml ends in the next 3 days
#   5. the last scheduled run of each workflow is green. A run without an end does not count
#   6. master has a cache of Gradle. java-fast stays green when it cannot save one
#
# Prints one line for each fault. The file gets one line for each workflow that is green in check 5:
# ci/watch-issue.sh needs it to say that a workflow is green again. The lines go into a public issue.
# So they hold only names from our own files, numbers, days and our own commit IDs, never a text of the
# answers of GitHub: strangers can choose the name of a branch, a title or a user name.
# Needs GH_TOKEN with the right actions: read, and the full history of Git.
# Exit code 0: no fault. 1: a fault. 2: a check did not run.
set -euo pipefail
tools=$(cd "$(dirname "$0")" && pwd)
green=$(realpath -m "${1:-/dev/null}")
cd "${DOCVAULT_ROOT:-$tools/..}"

repository=artyomsv/scrivener
daily_hours=48
weekly_hours=192
cache_limit=7000000000 # bytes (T); GitHub deletes caches from 10 GB on
warn_days=3

fail() {
  echo "watch: $1" >&2
  exit 2
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
yq=$("$tools/load-tool.sh" yq) || fail "no yq"
: >"$work/found"
: >"$green"

found() {
  echo "$1" >>"$work/found"
}

get() { # address below the repository, file for the answer
  gh api "repos/$repository/$1" >"$2" 2>/dev/null || fail "GitHub does not answer: $1"
}

# How many hours may be between two starts. Nothing when the workflow has no schedule, and "mixed" when
# it has a daily and a weekly one.
hours_of() { # file
  local crons cron minute hour day month weekday now hours=""
  crons=$("$yq" --output-format json 'explode(.)' "$1" |
    jq --raw-output '.on | objects | .schedule // [] | .[].cron') || fail "cannot read $1"
  while read -r cron; do
    [[ -n $cron ]] || continue
    read -r minute hour day month weekday <<<"$cron"
    [[ -n $minute && -n $hour && $day == "*" && $month == "*" && -n $weekday ]] ||
      fail "this check knows only daily and weekly schedules: $1"
    if [[ $weekday == "*" ]]; then now=$daily_hours; else now=$weekly_hours; fi
    if [[ ${hours:-$now} != "$now" ]]; then now=mixed; fi
    hours=$now
  done <<<"$crons"
  echo "$hours"
}

# When the newest change of a line with "cron:" reached master, in seconds. A squash merge has the time of
# the merge. The age of the file is not enough: an old workflow can get a schedule later.
schedule_since() { # file
  local since
  since=$(git log -1 --first-parent --format=%ct -G'cron:' -- "$1") || fail "cannot read the history of $1"
  [[ $since =~ ^[0-9]+$ ]] || fail "no commit has the schedule of $1"
  echo "$since"
}

check_schedule() { # workflow, hours, time of the schedule in seconds
  local name=$1 hours=$2 since=$3 last started=0
  get "actions/workflows/$name/runs?event=schedule&per_page=100" "$work/answer"
  "$tools/trusted-runs.sh" --all-results "$name" <"$work/answer" >"$work/runs" 2>/dev/null ||
    fail "cannot read the runs of $name"
  last=$(awk '$4 == "schedule" && !found++ { print $6 }' "$work/runs")
  if [[ -n $last ]]; then
    started=$(date --utc --date "$last" +%s) || fail "cannot read a time of $name"
  fi
  if [[ $since -gt $started ]]; then started=$since; fi
  [[ $started -lt $(($(date +%s) - hours * 3600)) ]] || return 0
  if [[ -n $last ]]; then
    found "\`$name\` did not start by its schedule for more than $hours hours. Last start: ${last%%T*}"
  else
    found "\`$name\` never started by its schedule, and its schedule exists for more than $hours hours"
  fi
}

# Reads the runs that check_schedule got. Each end that is not "success" is red, also a run that was
# cancelled or had no time left.
check_result() { # workflow
  local result run commit time
  read -r result run _ _ commit time < <(awk '$4 == "schedule" && $1 != "waiting"' "$work/runs") || return 0
  if [[ $result == success ]]; then
    echo "\`$1\` is green in its last scheduled run $run of ${time%%T*}" >>"$green"
  else
    found "\`$1\` is red in its last scheduled run $run of ${time%%T*}, commit \`$commit\`"
  fi
}

# A workflow file with a fault gives a run without a job.
check_starts() { # workflow
  local name=$1 result run commit jobs count=0 last=""
  get "actions/workflows/$name/runs?branch=master&per_page=100" "$work/answer"
  "$tools/trusted-runs.sh" --all-results "$name" <"$work/answer" >"$work/runs" 2>/dev/null ||
    fail "cannot read the runs of $name"
  while read -r result run _ _ commit _; do
    case $result in
      startup_failure) ;;
      failure)
        get "actions/runs/$run/jobs?per_page=1" "$work/answer"
        jobs=$(jq '.total_count | numbers' "$work/answer") || fail "cannot read the jobs of $name"
        [[ -n $jobs ]] || fail "cannot read the jobs of $name"
        [[ $jobs -eq 0 ]] || return 0
        ;;
      *) return 0 ;;
    esac
    last=${last:-$commit}
    count=$((count + 1))
    if [[ $count -eq 3 ]]; then
      found "\`$name\` failed at its start three times in a row. Newest commit: \`$last\`"
      return 0
    fi
  done < <(awk '$1 != "waiting"' "$work/runs")
}

check_workflows() {
  local files file name state since hours scheduled=0
  [[ $(git rev-parse --is-shallow-repository) == false ]] || fail "the history of Git is not complete"
  # The address needs --paginate for more than 100 workflows, also old ones without a file.
  gh api --paginate "repos/$repository/actions/workflows?per_page=100" >"$work/workflows" 2>/dev/null ||
    fail "GitHub does not answer: actions/workflows"
  files=$(git ls-files -- ':(glob).github/workflows/*.yml' ':(glob).github/workflows/*.yaml')
  [[ -n $files ]] || fail "there is no workflow"
  while IFS= read -r file; do
    name=${file##*/}
    [[ $name =~ ^[a-z0-9-]+\.ya?ml$ ]] || fail "a workflow has a name that is not permitted"
    state=$(jq --slurp --raw-output --arg file "$file" '
      [.[].workflows[] | select(.path == $file)][0] // empty
      | if .state == "active" then "active" else "off" end' "$work/workflows") ||
      fail "cannot read the list of workflows"
    if [[ $state != active ]]; then
      found "\`$name\` is switched off, or GitHub does not know it"
      continue
    fi
    hours=$(hours_of "$file")
    if [[ -n $hours ]]; then scheduled=$((scheduled + 1)); fi
    if [[ $hours == mixed ]]; then
      found "\`$name\` has a daily and a weekly schedule. Nobody can see which one started a run: use two files"
    elif [[ -n $hours ]]; then
      since=$(schedule_since "$file")
      check_schedule "$name" "$hours" "$since"
      check_result "$name"
    fi
    check_starts "$name"
  done <<<"$files"
  # watch.yml has a schedule itself.
  [[ $scheduled -gt 0 || -s $work/found ]] || fail "no scheduled workflow found, so the search is broken"
}

check_cache() {
  local size
  get "actions/cache/usage" "$work/answer"
  size=$(jq '.active_caches_size_in_bytes | numbers' "$work/answer") || fail "cannot read the size of the cache"
  [[ $size =~ ^[0-9]+$ ]] || fail "cannot read the size of the cache"
  if [[ $size -ge $cache_limit ]]; then
    found "The cache of the repository has $((size / 1000000)) MB. The limit is $((cache_limit / 1000000)) MB"
  fi
}

# Without it each job with Java loads all libraries again, and only a warning in one log says why.
check_gradle_cache() {
  local count
  get "actions/caches?ref=refs/heads/master&key=gradle-&per_page=1" "$work/answer"
  count=$(jq '.total_count | numbers' "$work/answer") || fail "cannot read the list of caches"
  [[ $count =~ ^[0-9]+$ ]] || fail "cannot read the list of caches"
  if [[ $count -eq 0 ]]; then
    found "\`master\` has no cache of Gradle, so each job loads all libraries again. The job java-fast saves it"
  fi
}

# On the day after its end an entry stops each pull request.
check_entries() {
  local files file entries
  files=$(git ls-files -- ':(glob)ci/exceptions/*.yaml' ':(glob)**/quarantine.yaml')
  [[ -n $files ]] || fail "no list of exceptions found, so the search is broken"
  while IFS= read -r file; do
    [[ $file =~ ^[A-Za-z0-9._/-]+$ ]] || fail "a list of exceptions has a name that is not permitted"
    entries=$("$yq" --output-format json '.' "$file") || fail "cannot read $file"
    jq --null-input --raw-output --arg file "$file" --argjson entries "$entries" --argjson days "$warn_days" '
      def day: strptime("%Y-%m-%d") | mktime / 86400;
      def word: type == "string" and test("^[A-Za-z0-9 ._:@/()~-]{1,150}$");
      (now | strftime("%Y-%m-%d") | day) as $today
      | $entries // [] | if type == "array" then . else error("no list") end
      | to_entries[] | (.key + 1) as $number | .value
      | (if (.id? | word) then " `\(.id)`" else " number \($number)" end
          + if (.where? | word) then " for `\(.where)`" else "" end) as $name
      | (.until? | if type == "string" and test("^[0-9]{4}-[0-9]{2}-[0-9]{2}$") then . else null end) as $until
      | if $until == null then "`\($file)`: the entry\($name) has no end date"
        elif ($until | day) < $today then "`\($file)`: the entry\($name) ended on \($until)"
        elif ($until | day) <= $today + $days then "`\($file)`: the entry\($name) ends on \($until)"
        else empty end' >>"$work/found" || fail "cannot read the entries of $file"
  done <<<"$files"
}

check_workflows
check_cache
check_gradle_cache
check_entries
cat "$work/found"
[[ ! -s $work/found ]]
