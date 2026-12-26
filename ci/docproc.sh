#!/usr/bin/env bash
# Installs the packages of docproc with the Python of ci/tools.lock, looks for faults with Ruff and mypy,
# and runs the tests. A package without a hash, with another hash or without a ready file stops the
# install. The tests also start Java: the code of vault-crypto and job-contract (T-CRY-03), and the
# installed gateway. So JAVA_HOME must be the JDK of ci/tools.lock. Needs openssl.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ -n ${JAVA_HOME:-} ]] || {
  echo "docproc: JAVA_HOME is not set" >&2
  exit 1
}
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
sed -E 's/ *\\$//; /^ *--hash=/d' docproc/requirements.txt >"$work/without.txt"
if install "$work/without.txt" >"$work/log" 2>&1 || ! grep -q "Hashes are required" "$work/log"; then
  cat "$work/log" >&2
  echo "docproc: the planted package without a hash was not found" >&2
  exit 1
fi
echo "ok   a package without a hash stops the install"

install docproc/requirements.txt
"$python" -m pip check --disable-pip-version-check
install docproc/dev/requirements.txt
"$python" -m pip check --disable-pip-version-check

mkdir "$work/classpath"
CLASSPATH_FOLDER=$work/classpath ./gradlew --console=plain \
  --init-script docproc/tests/java/classpath.init.gradle.kts \
  :vault-crypto:writeClasspath :job-contract:writeClasspath :gateway:installDist
DOCVAULT_TEST_CLASSPATH=$(<"$work/classpath/vault-crypto"):$(<"$work/classpath/job-contract")
DOCVAULT_TEST_GATEWAY=$PWD/gateway/build/install/gateway/bin/gateway
export DOCVAULT_TEST_CLASSPATH DOCVAULT_TEST_GATEWAY PYTHONDONTWRITEBYTECODE=1

cd docproc
red=0
check() { # title, module and its words...
  local title=$1
  shift
  if "$python" -m "$@"; then
    echo "ok   $title"
  else
    echo "RED  $title"
    red=1
  fi
}

# The controls: the same checks with a planted fault must turn red, and for this reason.
planted() { # name, text that the tool must say, line with the fault, module and its words...
  local name=$1 reason=$2 file=$work/planted.py
  printf '%s\n' "$3" >"$file"
  shift 3
  if (
    check "planted" "$@" "$file"
    exit "$red"
  ) >"$work/log" 2>&1 || ! grep -qF "$reason" "$work/log"; then
    cat "$work/log" >&2
    echo "docproc: the planted $name was not found" >&2
    exit 1
  fi
  echo "ok   a planted $name turns the job red"
}
planted "format error" "would be reformatted" "x  =  1" ruff format --no-cache --check
planted "fault of Ruff" "F401" "import os" ruff check --no-cache
planted "type error" "[assignment]" 'x: int = "TEST"' mypy --cache-dir /dev/null

# Each check runs, also after a red one. pytest ends with an error when it finds no test.
check "format of Python" ruff format --no-cache --check .
check "faults that Ruff knows" ruff check --no-cache .
check "types of Python" mypy --cache-dir /dev/null
# The name of each test, but no page of bytes for a red one.
check "tests of docproc" pytest --override-ini=verbosity_test_cases=1
exit "$red"
