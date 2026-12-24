#!/usr/bin/env bash
# Installs the packages of docproc and runs its tests with the Python of ci/tools.lock.
# A package without a hash, with another hash or without a ready file stops the install.
set -euo pipefail
cd "$(dirname "$0")/.."

python=$(ci/load-tool.sh python)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

"$python" -m venv "$work/venv"
python=$work/venv/bin/python
install() { # list
  "$python" -m pip install --quiet --disable-pip-version-check --no-cache-dir --no-deps \
    --only-binary :all: --require-hashes --requirement "$1"
}

# The control: the same list with wrong hashes must stop the install, and for this reason.
sed -E "s/sha256:[0-9a-f]{64}/sha256:$(printf '0%.0s' {1..64})/" docproc/requirements.txt >"$work/wrong.txt"
if install "$work/wrong.txt" >"$work/log" 2>&1 || ! grep -q "DO NOT MATCH THE HASHES" "$work/log"; then
  cat "$work/log" >&2
  echo "docproc: the planted wrong hash was not found" >&2
  exit 1
fi
echo "ok   a wrong hash stops the install"

install docproc/requirements.txt
"$python" -m pip check --disable-pip-version-check

# Python ends with an error when it finds no test.
cd docproc
"$python" -B -m unittest discover --verbose --top-level-directory . --start-directory tests
