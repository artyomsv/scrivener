#!/usr/bin/env bash
# Runs the self-tests of the scans in security.yml. Each one runs, also after a red one.
set -euo pipefail
cd "$(dirname "$0")"

red=0
for test in secret-scan file-guard semgrep check-exceptions dependency-scan workflow-lint licence-check \
  private-mode-check image-scan image-licences; do
  echo "== $test"
  if ! ./test-"$test".sh; then
    echo "RED  test-$test.sh"
    red=1
  fi
done
exit "$red"
