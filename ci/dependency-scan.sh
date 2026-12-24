#!/usr/bin/env bash
# Looks for known faults in all libraries of the lock files (part 09, section 6). Red for a fault that
# is HIGH or CRITICAL and has a fixed version, and for malware. Others are only printed.
# An exception is an entry in ci/exceptions/dependencies.yaml.
#
# Exit code 0: nothing blocks. 1: a finding or a bad exception. 2: the scan did not run.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

ci/lock-packages.sh advisories >"$work/packages.json" || exit 2
jq --from-file ci/dependency-scan.jq "$work/packages.json" >"$work/all.json" || exit 2
jq 'map(select(.blocks))' "$work/all.json" >"$work/blocking.json"

jq --raw-output '.[] | select(.blocks | not) | "note \(.where): \(.text)"' "$work/all.json"
code=0
ci/check-exceptions.sh ci/exceptions/dependencies.yaml "$work/blocking.json" || code=$?
jq --raw-output --slurpfile blocking "$work/blocking.json" \
  '"dependency-scan: \(length) libraries in \(map(.file) | unique | length) lock files, \($blocking[0] | length) blocking findings"' \
  "$work/packages.json"
exit "$code"
