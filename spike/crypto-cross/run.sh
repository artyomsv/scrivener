#!/usr/bin/env bash
# Runs the cross test of E02-10 on a runner of GitHub. Needs java, docker and curl. Only made data.
set -euo pipefail
cd "$(dirname "$0")"

work=${RUNNER_TEMP:?}/cross
# The base image of the trial image (branch spike-2-ocr-image): python 3.13-slim-trixie
image=python@sha256:8ecf205d1da0963036b80808e1d91b2a92c6eb305ecf9e663b5b4934e33d0f1f
spec=../../docs/spec/01-keys-and-sessions.md
rfc=https://raw.githubusercontent.com/cfrg/draft-irtf-cfrg-hpke/5f503c564da00b0687b3de75f1dfbdfc4079ad31/test-vectors.json
mkdir "$work"
cp "$spec" "$work/spec.md"

container() { # network, command...
  local network=$1
  shift
  docker run --rm --network "$network" --read-only --tmpfs /tmp --user "$(id -u):$(id -g)" \
    --env HOME=/tmp --env PYTHONPATH=/work/site --env PYTHONDONTWRITEBYTECODE=1 \
    --volume "$PWD/python:/code:ro" --volume "$work:/work" --workdir /work "$image" "$@"
}
py() { container none python /code/cross.py "$@"; }
jv() { (cd "$work" && java -cp "$(cat "$SPIKE_CLASSPATH")" "$OLDPWD/java/Cross.java" "$@"); }

curl -sSfL --retry 3 -o "$work/rfc9180.json" "$rfc"
echo "61fc662f01996cd06d713dacf5e133167bd309a1f329442d53f1e21a47b3ede6  $work/rfc9180.json" | sha256sum -c
container bridge pip install --quiet --disable-pip-version-check --no-cache-dir --no-deps \
  --only-binary :all: --require-hashes --target /work/site -r /code/requirements.lock

echo "== Fixed values"
jv vectors spec.md rfc9180.json java.sha256
py vectors spec.md rfc9180.json python.sha256
cmp "$work/java.sha256" "$work/python.sha256"
echo "Both sides made the same message from the RFC values: $(cat "$work/java.sha256")"

echo "== Each side opens what the other side made"
jv keys java
py keys python
jv make java python
py make python java
jv check java python
py check python java

echo "== A changed byte in a file turns the run red"
planted() { # file, first command, second command, expected text...
  local file=$1 side=$2 own=$3 other=$4 text=$5 out
  cp "$work/$file" "$work/kept"
  printf '\377\377\377\377' | dd of="$work/$file" bs=1 seek=45 conv=notrunc status=none
  if cmp -s "$work/$file" "$work/kept"; then
    echo "The file did not change: $file"
    exit 1
  fi
  if out=$("$side" check "$own" "$other"); then
    echo "NOT FOUND: a changed byte in $file"
    exit 1
  fi
  grep -F "FAIL   $text" <<<"$out"
  cp "$work/kept" "$work/$file"
}
planted java/input-3-parts py python java "input 3-parts: opens"
planted python/packet-3-parts jv java python "PACKET 3-parts: opens"
echo "RESULT E02-10: Java and Python open each other's packets, streams and results"
