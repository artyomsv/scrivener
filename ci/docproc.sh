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
"$python" -m pip install --quiet --disable-pip-version-check --no-cache-dir --no-deps \
  --only-binary :all: --require-hashes --requirement docproc/requirements.lock
"$python" -m pip check --disable-pip-version-check

# Python ends with an error when it finds no test.
cd docproc
"$python" -B -m unittest discover --verbose --top-level-directory . --start-directory tests
