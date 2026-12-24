#!/usr/bin/env bash
# Looks for known faults in our images with Trivy (part 09, section 6). Red for a fault that is HIGH
# or CRITICAL and has a fixed version. Others are only printed. An exception is an entry in
# ci/exceptions/images.yaml. Red stops a candidate and a release, not a merge.
#
#   ci/image-scan.sh                each image of the bake file as "<name>:local". Also writes the
#                                   parts list (SBOM, CycloneDX) build/sbom/<name>.cdx.json
#   ci/image-scan.sh warn           the same for a merge: a finding is only a warning
#   ci/image-scan.sh sbom <file>... these parts lists instead of images. Give all of a release,
#                                   because an exception that no list needs is a fault
#
# Each run loads the newest database once and keeps nothing.
# Exit code 0: nothing blocks. 1: a finding or a bad exception. 2: the scan did not run.
# With "warn" only the findings lose their exit code. A bad exception, a database that does not load, a
# scan that stops and a missing parts list stay red.
set -euo pipefail
cd "$(dirname "$0")/.."

root=$PWD
exceptions=ci/exceptions/images.yaml
lists=$root/build/sbom
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "image-scan: $1" >&2
  exit 2
}

# It runs in an empty folder, because Trivy reads trivy.yaml and .trivyignore of the current one.
# An exception there would have no end date.
scanner() { # argument of Trivy...
  (cd "$work/empty" && "$trivy" "$@" --cache-dir "$work/cache" --quiet) >&2
}

load() { # option that names the database
  local try
  for try in 1 2 3; do
    if scanner image "$1"; then return; fi
    [[ $try -eq 3 ]] || sleep "${DOCVAULT_SCAN_PAUSE:-20}"
  done
  fail "cannot load the database ($1)"
}

report() { # name of the image, word of Trivy, its argument...
  local name=$1 parts
  shift
  scanner "$@" --skip-db-update --skip-java-db-update --skip-version-check --disable-telemetry \
    --format json --list-all-pkgs --output "$work/$name.json" || fail "$name: the scan stopped"
  # An image without one known part was not understood.
  parts=$(jq '[.Results[]?.Packages[]?] | length' "$work/$name.json") || fail "$name: no report"
  [[ $parts -gt 0 ]] || fail "$name: the scanner found no part"
  jq --arg where "$name" --from-file ci/image-scan.jq "$work/$name.json" >"$work/$name.findings" ||
    fail "$name: cannot read the report"
  echo "image-scan: $name has $parts parts"
}

scan_image() { # name
  report "$1" image --image-src docker --scanners vuln "$1:local"
  # Without "--scanners" the list holds only the parts. Its findings would be old tomorrow.
  scanner image --image-src docker --skip-db-update --skip-java-db-update --skip-version-check \
    --disable-telemetry --format cyclonedx --output "$lists/$1.cdx.json" "$1:local" ||
    fail "$1: no parts list"
  jq --exit-status '.bomFormat == "CycloneDX" and (.components | length) > 0' \
    "$lists/$1.cdx.json" >"$work/good" || fail "$1: the parts list is empty or missing"
  echo "image-scan: wrote build/sbom/$1.cdx.json"
}

trivy=$(ci/load-tool.sh trivy) || fail "no trivy"
mkdir "$work/empty"
mode=${1:-images}
case $mode in
  images | warn)
    [[ $# -le 1 ]] || fail "usage: $0 [warn|sbom <file>...]"
    names=$(ci/image-names.sh) || exit 2
    load --download-db-only
    # It names a JAR file that does not say its own name. A parts list has the names already.
    load --download-java-db-only
    rm -rf "$lists"
    mkdir -p "$lists"
    for name in $names; do scan_image "$name"; done
    ;;
  sbom)
    shift
    [[ $# -gt 0 ]] || fail "give the parts lists"
    load --download-db-only
    names=""
    for file in "$@"; do
      name=$(basename "$file")
      [[ -f $file && $name =~ ^[a-z][a-z0-9-]*\.cdx\.json$ ]] || fail "'$file' is no file <image>.cdx.json"
      name=${name%.cdx.json}
      [[ " $names " != *" $name "* ]] || fail "there are two lists of $name"
      names+=" $name"
      report "$name" sbom "$(realpath "$file")"
    done
    ;;
  *) fail "usage: $0 [warn|sbom <file>...]" ;;
esac

cat "$work"/*.findings | jq --slurp 'add' >"$work/all"
jq 'map(select(.blocks))' "$work/all" >"$work/blocking"
jq --raw-output '.[] | select(.blocks | not) | "note \(.where): \(.text)"' "$work/all"
code=0
ci/check-exceptions.sh "$exceptions" "$work/blocking" >"$work/result" || code=$?
cat "$work/result"
summary="$(wc -w <<<"$names") images, $(jq length "$work/blocking") blocking findings"
echo "image-scan: $summary"
if [[ $mode == warn && $code -eq 1 ]] && ! grep -qF "RED  $exceptions: " "$work/result"; then
  # GitHub shows this line on the page of the run.
  echo "::warning title=Image scan::$summary. They stop a candidate and a release, not this merge"
  exit 0
fi
exit "$code"
