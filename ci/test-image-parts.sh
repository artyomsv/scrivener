#!/usr/bin/env bash
# Tests ci/image-parts.sh with the real image docproc:local and planted faults in it. The parts lists of the
# faults come from the same scanner, so each case also shows that the scanner alone says nothing. Needs
# Docker, jq, and build/sbom/docproc.cdx.json of ci/image-scan.sh.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
clean_up() {
  docker image rm --force test-parts:{entry,library,licence,lost} >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT
trivy=$(ci/load-tool.sh trivy)
list=build/sbom/docproc.cdx.json
cases=0
red=0

check() { # title, exit code, text that the output must hold, image, parts list
  local code=0
  cases=$((cases + 1))
  ci/image-parts.sh docproc "$4" "$5" >"$work/out" 2>&1 || code=$?
  if [[ $code -eq $2 ]] && grep -qF -- "$3" "$work/out"; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: exit %s, %s\n  actual:   exit %s, %s\n' "$1" "$2" "$3" "$code" "$(<"$work/out")"
  fi
}

plant() { # tag. The Dockerfile comes from the input. Writes the parts list <tag>.json
  docker buildx build --quiet --load --network none --tag "test-parts:$1" --file - "$work/files" >/dev/null
  (cd "$work/files" && "$trivy" image --image-src docker --skip-db-update --skip-java-db-update --skip-version-check --disable-telemetry \
    --cache-dir "$work/cache" --format cyclonedx --output "$work/$1.json" --quiet "test-parts:$1")
}

mkdir "$work/files"
container=$(docker create --network none docproc:local TEST)
docker cp --quiet "$container:/var/lib/dpkg/status" "$work/status"
docker cp --quiet --follow-link "$container:/usr/lib/x86_64-linux-gnu/libz.so.1" "$work/files/libTEST.so.1"
docker rm "$container" >/dev/null
awk 'BEGIN { RS = ""; ORS = "\n\n" } !/^Package: zlib1g\n/' "$work/status" >"$work/files/status"
: >"$work/files/empty"

check "docproc has the way of each library" 0 "image-parts: docproc has " docproc:local "$list"

plant entry <<<$'FROM docproc:local\nCOPY status /var/lib/dpkg/status'
check "planted fault: a library without the entry of its package" 1 "is of zlib1g, which has no entry" \
  test-parts:entry "$work/entry.json"
plant library <<<$'FROM docproc:local\nCOPY libTEST.so.1 /usr/lib/x86_64-linux-gnu/libTEST.so.1'
check "planted fault: a library of no package" 1 \
  "/usr/lib/x86_64-linux-gnu/libTEST.so.1 is in no list of a package" test-parts:library "$work/library.json"
plant licence <<<$'FROM docproc:local\nCOPY empty /usr/share/doc/zlib1g/copyright'
check "planted fault: a package without its licence text" 1 "zlib1g has no licence text" \
  test-parts:licence "$work/licence.json"
plant lost <<<$'FROM scratch\nCOPY empty /TEST'
check "planted fault: docproc without the list of its packages" 1 "the image has no list of its packages" \
  test-parts:lost "$work/lost.json"
jq 'del(.components[] | select(.name == "zlib1g"))' "$list" >"$work/short.json"
check "planted fault: a package that the parts list does not have" 1 "zlib1g is not in the parts list" \
  docproc:local "$work/short.json"
check "no parts list" 2 "is missing" docproc:local "$work/TEST.json"

echo "$cases cases, $red red"
[[ $red -eq 0 ]]
