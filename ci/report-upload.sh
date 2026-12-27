#!/usr/bin/env bash
# Asks ci/report-guard.sh if a folder with reports can be uploaded, and says it in the summary of the job
# with the size of the folder (part 11, section 7.8).
#
#   ci/report-upload.sh <what> <report folder> <secrets folder of the stack>
#
# Writes "upload=yes" to GITHUB_OUTPUT only when the guard was green for exactly the files that are in the
# folder then. When only the size stops it, the script deletes the folder "pictures" and asks again. Tests
# write their pictures there, also green ones. The trace and the last picture of a red test are not there.
# The upload leaves out hidden files and is red without another file, so then there is no "upload=yes".
# Exit code 0, also without an upload or when the pictures cannot be deleted: this never changes the result of
# the tests. 2: wrong call.
set -euo pipefail

[[ $# -eq 3 && -n ${GITHUB_OUTPUT:-} && -n ${GITHUB_STEP_SUMMARY:-} ]] || {
  echo "usage: $0 <what> <report folder> <secrets folder>, in a job of GitHub" >&2
  exit 2
}
what=$1
guard=$(dirname "$0")/report-guard.sh
log=$(mktemp)
trap 'rm -f "$log"' EXIT

ask() { # Sets "size" and "reason", which is empty when the folder can be uploaded
  local code=0 bytes="" limit=""
  "$guard" "$1" "$2" 2>&1 | tee "$log" || code=${PIPESTATUS[0]}
  read -r bytes limit < <(sed -nE 's/^report-guard: the folder has ([0-9]+) bytes of ([0-9]+)$/\1 \2/p' "$log") || true
  size="size not known"
  if [[ -n $limit ]]; then size=$(awk -v a="$bytes" -v b="$limit" 'BEGIN { printf "%.1f of %d MB", a / 1e6, b / 1e6 }'); fi
  reason=""
  if [[ $code -eq 0 ]]; then return; fi
  if [[ -n $limit && $bytes -gt $limit ]] && grep -qE '^report-guard: [0-9]+ files checked, 1 findings$' "$log"; then
    reason=size
  elif [[ $code -eq 1 ]]; then
    reason="a finding, see the log of this step"
  else
    reason="the check did not run"
  fi
}

has_file() { # folder. A file that is not hidden and not in a hidden folder
  [[ -n $(find "$1" -mindepth 1 -name '.*' -prune -o -type f -print -quit) ]]
}

ask "$2" "$3"
note=""
if [[ $reason == size && -d $2/pictures ]]; then
  before=$size
  if rm -rf "$2/pictures"; then
    note=" The pictures are left out, because with them it was $before."
    ask "$2" "$3"
    if [[ -z $reason ]] && ! has_file "$2"; then reason="size, and only pictures were there"; fi
  else
    reason="size, and the pictures cannot be deleted"
  fi
elif [[ -z $reason ]] && ! has_file "$2"; then
  reason="there are only hidden files"
fi
if [[ -z $reason ]]; then
  echo "upload=yes" >>"$GITHUB_OUTPUT"
  text="$what: $size, may be uploaded.$note"
else
  text="$what: $size. No report was uploaded, reason: $reason.$note"
fi
if [[ -n $reason$note ]]; then echo "::warning title=Reports::$text"; fi
printf '\n%s\n' "$text" >>"$GITHUB_STEP_SUMMARY"
