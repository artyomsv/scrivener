#!/usr/bin/env bash
# Compares the findings of a scan with its file of exceptions (part 09, section 6). Each scan that
# has a file in ci/exceptions/ uses this script, so the rules are the same everywhere.
#
#   ci/check-exceptions.sh <exceptions.yaml> <findings.json>
#
# findings.json is one JSON array: [{"ids": ["<id>", "<other name>"], "where": "<folder>", "text": "<text>"}]
# An exception fits when its "id" is one of the IDs and its "where" is equal.
# Exit code 0: each finding has an exception, and each exception is good and used. 1: a fault.
# 2: a file cannot be read.
set -euo pipefail

max_days=90

fail() {
  echo "check-exceptions: $1" >&2
  exit 2
}

[[ $# -eq 2 ]] || fail "usage: $0 <exceptions.yaml> <findings.json>"
yq=$("$(dirname "$0")/load-tool.sh" yq) || fail "no yq"
entries=$("$yq" --output-format json '.' "$1") || fail "cannot read $1"

report=$(
  jq --null-input --raw-output --arg file "$1" --argjson max_days "$max_days" \
    --argjson entries "$entries" --slurpfile findings "$2" '
    def day: strptime("%Y-%m-%d") | mktime / 86400;
    # jq turns February 30 into March 2, so the date must come back equal.
    def is_day: . as $text
      | type == "string" and test("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
      and (try (strptime("%Y-%m-%d") | mktime | strftime("%Y-%m-%d") == $text) catch false);
    def fits($entry): .where == $entry.where and any(.ids[]; . == $entry.id);
    def faults($all; $findings; $today):
      . as $entry
      | if type != "object" or (keys != ["id", "reason", "until", "where"])
          or any(.[]; type != "string" or test("^\\s*$"))
        then "an entry needs id, where, reason and until, and nothing else: \(tojson)"
        else
          "\(.id) in \(.where)" as $name
          | (if (.until | is_day) | not then "\($name): until is no date"
             elif (.until | day) < $today then "\($name): ended on \(.until)"
             elif (.until | day) > $today + $max_days
             then "\($name): ends on \(.until), more than \($max_days) days from now"
             else empty end),
            (if any($findings[]; fits($entry)) | not
             then "\($name): the scan does not find this, delete the entry" else empty end),
            (if [$all[] | select(type == "object" and .id == $entry.id and .where == $entry.where)] | length > 1
             then "\($name): there are two entries" else empty end)
        end;

    if $entries | type | IN("array", "null") | not
    then error("\($file) is no list") else ($entries // []) end
    | . as $all
    | if ($findings | length) != 1 or ($findings[0] | type) != "array"
        or any($findings[0][]; (.ids | type) != "array" or (.where | type) != "string")
      then error("the findings are no list") else $findings[0] end
    | . as $findings
    | (now | strftime("%Y-%m-%d") | day) as $today
    | ($all[] | faults($all; $findings; $today) | "RED  \($file): \(.)"),
      ($findings[] as $finding
        | first(($all[] | select(type == "object") | . as $entry | select($finding | fits($entry))), null)
        | if . == null then "RED  \($finding.where): \($finding.text)"
          else "ok   \($finding.where): \($finding.text). Exception until \(.until)" end)
  '
) || fail "cannot compare $1 with the findings"

[[ -z $report ]] || echo "$report"
if grep -q '^RED' <<<"$report"; then exit 1; fi
