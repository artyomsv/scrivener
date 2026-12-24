#!/usr/bin/env bash
# Checks the made files of testdata/made (part 10, section 3): the script tools/test-files writes the
# same bytes again, each page shows the TEST line, and the checks find planted faults.
#
#   ci/made-files.sh <new folder>
#
# The folder gets the files that the script writes now. To change a made file, change the script,
# push, take the artifact "made-files" of the red job, look at each page and commit it.
# Needs Linux on x86_64 with Python 3.12, because requirements.txt holds only these files.
set -euo pipefail
[[ $# -eq 1 && ! -e $1 ]] || {
  echo "usage: $0 <new folder>" >&2
  exit 2
}
mkdir -p "$1"
new=$(cd "$1" && pwd)
cd "$(dirname "$0")/.."

tool=tools/test-files
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export PYTHONDONTWRITEBYTECODE=1
python=$work/venv/bin/python

python3.12 -m venv "$work/venv"
"$python" -m pip install --quiet --disable-pip-version-check --require-hashes --only-binary :all: \
  --no-deps --requirement "$tool/requirements.txt"
ruff=$(ci/load-tool.sh ruff)

"$python" "$tool/make.py" "$new"
red=0
check() { # title, command...
  local title=$1
  shift
  if "$@"; then
    echo "ok   $title"
  else
    echo "RED  $title"
    red=1
  fi
}
check "format of the script" "$ruff" format --no-cache --diff "$tool"
check "lint of the script" "$ruff" check --no-cache "$tool"
check "the checks find planted faults" "$python" -m unittest discover --start-directory "$tool" --pattern 'test_*.py'
check "testdata/made holds exactly the files of the script" "$python" "$tool/check.py" testdata/made "$new"
exit "$red"
