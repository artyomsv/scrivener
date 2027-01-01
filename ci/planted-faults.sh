#!/usr/bin/env bash
# For the tests in this folder: looks for planted faults at the same time, as many as the machine has
# cores. The test has the function "same" and its own folder $work. Each command prints "found" and
# ends with 0. Everything else is red, also a command that was stopped and has no result.
# "start_later" alone starts any other command in the same way, and the test reads its file after "wait".
set -euo pipefail

work=${work:?set by the test}
fault_titles=()

start_later() { # file for the output, command. Without a good end there is no file
  # A test can have its own function "jobs", so "builtin". And no "|": there it always finds 0 jobs.
  while builtin jobs -rp >"$work/running" && [[ $(wc -l <"$work/running") -ge $(nproc) ]]; do
    wait -n || true
  done
  # The name changes at the end, so half a result is no result.
  { "${@:2}" >"$1.part" 2>&1 && mv "$1.part" "$1"; } &
}

fault_later() { # title, command
  local number=${#fault_titles[@]}
  fault_titles+=("$1")
  start_later "$work/fault.$number" "${@:2}"
}

fault_results() { # In the order of the starts
  local number
  wait
  for number in "${!fault_titles[@]}"; do
    same "planted fault: ${fault_titles[number]}" found "$(cat "$work/fault.$number" 2>/dev/null || echo "no result")"
  done
}
