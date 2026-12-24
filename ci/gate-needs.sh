#!/usr/bin/env bash
# The gate sees only the jobs in its list "needs", so a job outside the list can be red and nobody
# notices. This check compares the list with all jobs of the workflow.
#
#   ci/gate-needs.sh [workflow file]
#
# It reads the layout that Prettier writes, see ci/format.sh.
# Exit code 1: the lists are different. Exit code 2: the file cannot be read.
set -euo pipefail

file=${1:-$(dirname "$0")/../.github/workflows/ci.yml}
[[ -f $file ]] || {
  echo "gate-needs: no file '$file'" >&2
  exit 2
}

# One line "job <name>" for each job, and "need <name>" for each entry in the list of the job gate.
found=$(
  awk '
    /^[^ #]/ { in_jobs = ($0 ~ /^jobs:/); next }
    !in_jobs { next }
    { sub(/(^|[ ])#.*/, "") }
    /^  [^ ]/ {
      job = $1
      gsub(/[:"\047]/, "", job)
      in_needs = 0
      if (job != "gate") print "job " job
      next
    }
    /^    [^ ]/ { in_needs = (job == "gate" && $1 == "needs:"); sub(/^ *needs:/, "") }
    in_needs {
      gsub(/[^A-Za-z0-9_-]+/, " ")
      count = split($0, word, " ")
      for (i = 1; i <= count; i++) if (word[i] != "-") print "need " word[i]
    }
  ' "$file"
)
jobs=$(sed -n 's/^job //p' <<<"$found" | LC_ALL=C sort)
needs=$(sed -n 's/^need //p' <<<"$found" | LC_ALL=C sort)
if [[ -z $jobs || -z $needs ]]; then
  echo "gate-needs: no jobs or no gate in '$file'" >&2
  exit 2
fi
if [[ $jobs != "$needs" ]]; then
  echo "RED  the list of the gate (>) is not the list of all jobs (<)"
  diff <(echo "$jobs") <(echo "$needs") || true
  exit 1
fi
echo "ok   the gate needs each of the $(wc -l <<<"$jobs" | tr -d ' ') jobs"
