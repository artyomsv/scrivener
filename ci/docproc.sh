#!/usr/bin/env bash
# Installs the packages of docproc with the Python of ci/tools.lock, looks for faults with Ruff and mypy,
# and runs the tests. A package without a hash, with another hash or without a ready file stops the
# install. The tests also start Java: the code of vault-crypto and job-contract (T-CRY-03), and the
# installed gateway. So JAVA_HOME must be the JDK of ci/tools.lock. Needs openssl.
#
#   ci/docproc.sh         all of this, with the Python of ci/tools.lock
#   ci/docproc.sh image   only the tests, inside of the image "docproc:local": with its Python, its packages,
#                         its libraries and its program. So a library that the small image lacks is red
#                         here. The tools for the tests come from outside and are only readable
#   ci/docproc.sh signatures <folder>
#                         only for the full run: the virus scan in the image with the official signatures
#                         of this folder. No other test runs
set -euo pipefail
cd "$(dirname "$0")/.."

[[ -n ${JAVA_HOME:-} ]] || {
  echo "docproc: JAVA_HOME is not set" >&2
  exit 1
}
python=$(ci/load-tool.sh python)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

install_tools() { # folder of the tree
  "$python" -m pip install --quiet --disable-pip-version-check --no-cache-dir --no-deps --only-binary :all: \
    --require-hashes --target "$1/tools" --requirement docproc/dev/requirements.txt
}

make_java() { # sets the places of the Java programs
  mkdir "$work/classpath"
  CLASSPATH_FOLDER=$work/classpath ./gradlew --console=plain \
    --init-script docproc/tests/java/classpath.init.gradle.kts \
    :vault-crypto:writeClasspath :job-contract:writeClasspath :gateway:installDist
  classpath=$(<"$work/classpath/vault-crypto"):$(<"$work/classpath/job-contract")
  gateway=$PWD/gateway/build/install/gateway/lib
}

# In one container the tests use only one core, and all other checks of the machine end long before them. So
# two containers run them at the same time. The first one runs these files, the second one all others.
first_half=(tests/test_channel.py tests/test_clamscan.py tests/test_contract.py tests/test_cross.py tests/test_crypto.py
  tests/test_file_type.py tests/test_hostile_page.py tests/test_job.py tests/test_layout.py tests/test_numbers.py)

results() { # number of tests, log... True when the logs have so many green tests together
  local all=$1 log passed sum=0
  shift
  for log in "$@"; do
    passed=$(sed -nE 's/^=+ ([0-9]+) passed in .*/\1/p' "$log")
    [[ -n $passed ]] || return 1
    sum=$((sum + passed))
  done
  [[ $sum -eq $all ]]
}

test_halves() {
  local ignored=(--ignore=tests/test_official_signatures.py) one=() file running all red=0
  for file in "${first_half[@]}"; do
    [[ -f docproc/$file ]] || {
      echo "docproc: there is no file docproc/$file" >&2
      exit 1
    }
    one+=("$file")
    ignored+=("--ignore=$file")
  done
  in_image -m pytest --collect-only --quiet --ignore=tests/test_official_signatures.py >"$work/all"
  all=$(sed -nE 's/^([0-9]+) tests collected in .*/\1/p' "$work/all")
  in_image -m pytest --durations=0 --durations-min=0.3 --override-ini=verbosity_test_cases=1 "${one[@]}" >"$work/half-1" 2>&1 &
  running=$!
  in_image -m pytest --durations=0 --durations-min=0.3 --override-ini=verbosity_test_cases=1 "${ignored[@]}" >"$work/half-2" 2>&1 || red=1
  wait "$running" || red=1
  cat "$work/half-1" "$work/half-2"
  [[ $red -eq 0 ]] || exit 1
  # A skipped test and one that is in no half are missing here. The control: one half alone is not enough.
  if [[ -z $all ]] || ! results "$all" "$work/half-1" "$work/half-2" || results "$all" "$work/half-1"; then
    echo "docproc: the two halves did not run each of the ${all:-?} tests once" >&2
    exit 1
  fi
  echo "ok   the two halves ran all $all tests"
}

# The tree of the tests in the container is /test. Its program and its schemas are links into the image.
test_image() {
  local tree=$work/test part place parts=()
  local contract=job-contract/src/main/resources/contract samples=job-contract/src/test/resources
  local vectors=vault-crypto/src/test/vectors made=testdata/made
  make_java
  mkdir -p "$tree/docproc" "$tree/$contract" "$tree/$samples" "$tree/java" "$tree/$vectors" "$tree/$made"
  cp -R docproc/tests docproc/pyproject.toml "$tree/docproc/"
  cp -R "$samples/samples" "$tree/$samples/"
  cp -R "$vectors/." "$tree/$vectors/"
  cp -R "$made/." "$tree/$made/"
  cp -R "$gateway" "$tree/gateway"
  ln -s /app/docproc "$tree/docproc/docproc"
  ln -s /app/contract/v1 "$tree/$contract/v1"
  IFS=: read -r -a parts <<<"$classpath"
  classpath=""
  for part in "${parts[@]}"; do
    if [[ ! -e $part ]]; then continue; fi
    place=java/$((${#classpath}))-$(basename "$part")
    cp -R "$part" "$tree/$place"
    classpath+=:/test/$place
  done
  install_tools "$tree"
  chmod -R a+rX "$tree"
  test_halves
  # The control: Docker lays an empty file over one library of Debian. The tests must see it, and for this reason.
  if in_image --volume /dev/null:/usr/lib/x86_64-linux-gnu/libstdc++.so.6:ro -- -m pytest >"$work/log" 2>&1 ||
    ! grep -q 'libstdc++.so.6: file too short' "$work/log"; then
    tail -n 40 "$work/log"
    echo "docproc: the tests did not see that a library is missing" >&2
    exit 1
  fi
  echo "ok   planted fault: the tests see a missing library"
  mkdir "$work/empty"
  if in_image --volume "$work/empty:/usr/lib/x86_64-linux-gnu/gconv:ro" -- -m pytest tests/test_clamscan.py >"$work/log" 2>&1 ||
    ! grep -q '^FAILED tests/test_clamscan.py::test_a_virus_in_another_character_set' "$work/log"; then
    tail -n 40 "$work/log"
    echo "docproc: the tests did not see that the tables of the character sets are missing" >&2
    exit 1
  fi
  echo "ok   planted fault: the tests see that the tables of the character sets are missing"
}

# The container has the memory of the sandbox (L38), because the official set needs about 1 GB.
test_signatures() { # folder with the three files
  local tree=$work/test set=$work/set name
  mkdir -p "$tree/docproc" "$tree/job-contract/src/main/resources/contract" "$tree/job-contract/src/test/resources" "$set"
  for name in main daily bytecode; do cp "$1/$name.cvd" "$set/"; done
  cp -R docproc/tests docproc/pyproject.toml "$tree/docproc/"
  cp -R job-contract/src/test/resources/samples "$tree/job-contract/src/test/resources/"
  ln -s /app/docproc "$tree/docproc/docproc"
  ln -s /app/contract/v1 "$tree/job-contract/src/main/resources/contract/v1"
  install_tools "$tree"
  chmod -R a+rX "$tree" "$set"
  docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
    --memory 4g --memory-swap 4g --tmpfs /tmp:size=1g,mode=1777,noexec,nosuid,nodev \
    --volume "$tree:/test:ro" --volume "$set:/signatures/current:ro" --workdir /test/docproc \
    --env TMPDIR=/tmp --env HOME=/tmp --env PYTHONPATH=/test/tools --entrypoint python docproc:local \
    -m pytest --override-ini=verbosity_test_cases=1 tests/test_official_signatures.py
}

# The image has no openssl program. The one of this machine works with the libraries of the image.
in_image() { # [word of docker run... --] word of Python...
  local tree=$work/test more=()
  if [[ $1 == --volume ]]; then
    while [[ $1 != -- ]]; do
      more+=("$1")
      shift
    done
    shift
  fi
  docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges --memory 2g \
    --tmpfs /tmp:size=512m,mode=1777,noexec,nosuid,nodev --volume "$tree:/test:ro" --volume "$JAVA_HOME:/jdk:ro" \
    --volume "$(command -v openssl):/usr/local/bin/openssl:ro" --workdir /test/docproc \
    --env TMPDIR=/tmp --env HOME=/tmp --env JAVA_HOME=/jdk --env PYTHONPATH=/test/tools \
    --env "DOCVAULT_TEST_CLASSPATH=${classpath#:}" --env DOCVAULT_TEST_GATEWAY=/test/gateway \
    ${more[@]+"${more[@]}"} --entrypoint python docproc:local "$@"
}

case ${1:-} in
  image)
    test_image
    exit
    ;;
  signatures)
    test_signatures "$2"
    exit
    ;;
esac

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
# Without the word --require-hashes, pip installs a list that has no hash at all and says nothing.
sed -E 's/ *\\$//; /^ *--hash=/d' docproc/requirements.txt >"$work/none.txt"
if install "$work/none.txt" >"$work/log" 2>&1 || ! grep -q "Hashes are required" "$work/log"; then
  cat "$work/log" >&2
  echo "docproc: the planted list without any hash was not found" >&2
  exit 1
fi
echo "ok   a list without any hash stops the install"
# Only the first package has no hash. The others are good.
awk '/^[A-Za-z]/ { count++ }
  count == 1 { if (/^ *--hash=/) next; sub(/ *\\$/, "") }
  { print }' docproc/requirements.txt >"$work/without.txt"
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

make_java
export DOCVAULT_TEST_CLASSPATH=$classpath DOCVAULT_TEST_GATEWAY=$gateway PYTHONDONTWRITEBYTECODE=1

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
format=(ruff format --config pyproject.toml --no-cache --check)
faults=(ruff check --config pyproject.toml --no-cache)
types=(mypy --cache-dir /dev/null)
planted "format error" "would be reformatted" "x  =  1" "${format[@]}"
planted "fault of Ruff" "F401" "import os" "${faults[@]}"
planted "type error" "[assignment]" 'x: int = "TEST"' "${types[@]}"
# Only our settings find these: a line may have 100 characters, no "print", and each function has types.
long=$(printf 'T%.0s' {1..39})
planted "format error of our settings" "would be reformatted" $'x = max(\n    "'"$long"'", "'"$long"$'"\n)' "${format[@]}"
planted "fault of our settings" "T201" 'print("TEST")' "${faults[@]}"
planted "type error of our settings" "[no-untyped-def]" $'def test(x):\n    return x' "${types[@]}"

# It builds the image and is in no package. The settings are those of docproc.
builder=../deploy/images/docproc-root.py
# Each check runs, also after a red one. pytest ends with an error when it finds no test.
check "format of Python" "${format[@]}" . "$builder"
check "faults that Ruff knows" "${faults[@]}" . "$builder"
check "types of Python" "${types[@]}"
check "types of the program that builds the image" "${types[@]}" "$builder"
# The name of each test, but no page of bytes for a red one.
# This machine has no clamscan and no signatures: those two run in the image.
check "tests of docproc" pytest --override-ini=verbosity_test_cases=1 --ignore=tests/test_clamscan.py \
  --ignore=tests/test_official_signatures.py
exit "$red"
