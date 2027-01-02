#!/usr/bin/env bash
# Decides if a workflow is green. Reads the JSON of all job results from standard input. A workflow
# with one job gives the JSON of its steps instead: ${{ toJSON(steps) }}. Only steps with an id are in it.
#
#   env:
#     NEEDS: ${{ toJSON(needs) }}
#   run: ci/gate.sh <<<"$NEEDS"
#
# "skipped" is accepted only for a job or step that "changes" switched off by name with
# "<name>=false". A red "changes" is red here like any other.
# Exit code 1: a job is not green. Exit code 2: the input cannot be read.
set -euo pipefail

report=$(
  jq --slurp --raw-output '
    if length != 1 or (.[0] | type) != "object" or (.[0] | length) == 0
    then error("no job results") else .[0] end
    | (.changes.outputs // {}) as $switch
    | to_entries[]
    | (.value.result // .value.outcome // "no result") as $result
    | if $result == "success" or $result == "cancelled" then "ok   \(.key): success"
      elif $result == "skipped" and $switch[.key] == "false" then "ok   \(.key): switched off"
      elif $result == "skipped" then "RED  \(.key): skipped without an order"
      else "RED  \(.key): \($result)" end
  '
) || {
  echo "gate: cannot read the job results" >&2
  exit 2
}

echo "$report"
if grep -q '^RED' <<<"$report"; then exit 1; fi
