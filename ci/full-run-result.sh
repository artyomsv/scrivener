#!/usr/bin/env bash
# Writes full-run.json (part 11, section 4.6) from the results of the jobs. Each area is one job.
#
#   COMMIT=<commit> RUN=<run> ATTEMPT=<attempt> UNSTABLE=<JSON> ci/full-run-result.sh <new file> <<<"$NEEDS"
#
# NEEDS is ${{ toJSON(needs) }}. The job "commit" is no area. UNSTABLE is the list of
# ci/full-browser-set.sh, or empty when this area did not get so far.
# Exit code 0: written, also for a red area; ci/gate.sh decides about the run. 2: a value is wrong.
set -euo pipefail

fail() {
  echo "full-run-result: $1" >&2
  exit 2
}

[[ $# -eq 1 ]] || fail "usage: $0 <new file>"
[[ ${COMMIT:-} =~ ^[0-9a-f]{64}$ ]] || fail "COMMIT is no full commit ID"
[[ ${RUN:-} =~ ^[0-9]+$ && ${ATTEMPT:-} =~ ^[0-9]+$ ]] || fail "RUN or ATTEMPT is no number"
unstable=${UNSTABLE:-null}

jq --slurp --exit-status --arg commit "$COMMIT" --argjson run "$RUN" --argjson attempt "$ATTEMPT" \
  --argjson unstable "$unstable" '
  if length != 1 or (.[0] | type) != "object" then error("no job results") else .[0] end
  | del(.commit) | if length == 0 then error("no area") else . end
  | if $unstable == null or ($unstable | type == "array" and all(.[]; (keys == ["file", "title"])))
    then . else error("no list of tests") end
  | { fullRunVersion: 1, commit: $commit, run: $run, attempt: $attempt,
      images: null,
      areas: map_values(.result),
      unstable: $unstable }
' >"$1" || fail "cannot read the results"
