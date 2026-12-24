#!/usr/bin/env bash
# The one place that decides which run of GitHub Actions counts as a proof (part 11, section 3,
# rule 11). A name is no proof: a fork can also have a branch master, and each workflow can have a
# job "ci gate". Each script that reads a result or an artifact of a run asks here first.
#
#   gh api <address of runs or of one run> | ci/trusted-runs.sh [option] <workflow file, like ci.yml>
#
# Prints one line for each run that is a proof, the newest first:
#
#   <result> <run> <attempt> <event> <commit> <time of the start>
#
# The result is "success". A start by hand belongs to the newest master, so its commit says nothing:
# read the commit from the artifact.
#   --all-results   also our runs that are not green. The result is then the word of GitHub, or
#                   "waiting" when the run has no end yet. For a message, never for a proof
#   --pull-request  runs of pull requests from our own branches instead. Only for
#                   ci/merge-check.sh, which a person uses before a merge
#
# No text that a stranger can choose is ever printed, also not in a message.
# Exit code 0: the answer was read, also when no run is a proof. 2: it cannot be read.
set -euo pipefail

repository=artyomsv/scrivener

fail() {
  echo "trusted-runs: $1" >&2
  exit 2
}

results='["success"]'
events='["push", "schedule", "workflow_dispatch"]'
branch=master
while [[ ${1:-} == --* ]]; do
  case $1 in
    --all-results) results=null ;;
    --pull-request)
      events='["pull_request"]'
      branch=""
      ;;
    *) fail "unknown option" ;;
  esac
  shift
done
[[ $# -eq 1 && $1 =~ ^[a-z0-9-]+\.ya?ml$ ]] || fail "give the name of one workflow file"

# jq for Windows ends its lines with CR and LF.
lines=$(
  jq --null-input --raw-output --arg path ".github/workflows/$1" --arg repository "$repository" \
    --arg branch "$branch" --argjson events "$events" --argjson results "$results" '
    def runs:
      if type == "object" and (.workflow_runs | type) == "array" then .workflow_runs[]
      elif type == "object" and (.id | type) == "number" then .
      else error("no list of runs") end;
    def result:
      if .status != "completed" then "waiting"
      elif .conclusion | type == "string" and test("^[a-z_]+$") then .conclusion
      else "unknown" end;
    def faults:
      [ (select(.path != $path) | "workflow"),
        (select(.repository.full_name != $repository) | "repository"),
        (select(.head_repository.full_name != $repository) | "head repository"),
        (select($branch != "" and .head_branch != $branch) | "branch"),
        (select(.event as $event | $events | index([$event]) == null) | "event"),
        (select(.head_sha | type != "string" or (test("^[0-9a-f]{64}$") | not)) | "commit"),
        (select(.created_at | type != "string"
          or (test("^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$") | not)) | "time"),
        (select([.id, .run_attempt] | any(type != "number")) | "number"),
        (result as $result | select($results != null and ($results | index([$result]) == null))
          | "result") ];

    [inputs] | if length == 0 then error("no answer") else [.[] | runs] end
    | sort_by(.created_at, .id) | reverse[]
    | faults as $faults
    | if $faults == [] then "\(result) \(.id) \(.run_attempt) \(.event) \(.head_sha) \(.created_at)"
      else "no proof: run \(.id | if type == "number" then . else "?" end), wrong \($faults | join(", "))" end
  ' 2>/dev/null | tr -d '\r'
) || fail "cannot read the answer of GitHub"

sed -n 's/^no proof: /trusted-runs: no proof: /p' <<<"$lines" >&2
sed -e '/^no proof: /d' -e '/^$/d' <<<"$lines"
