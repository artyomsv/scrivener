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
# A program without a package, for example Python, is a row in ci/image-programs. It is scanned and
# comes into the parts list like the other parts.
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

report() { # name of the image, name of the report, word of Trivy, its argument...
  local where=$1 name=$2 parts
  shift 2
  scanner "$@" --skip-db-update --skip-java-db-update --skip-version-check --disable-telemetry \
    --format json --list-all-pkgs --output "$work/$name.json" || fail "$name: the scan stopped"
  # An image without one known part was not understood.
  parts=$(jq '[.Results[]?.Packages[]?] | length' "$work/$name.json") || fail "$name: no report"
  [[ $parts -gt 0 ]] || fail "$name: the scanner found no part"
  jq --arg where "$where" --from-file ci/image-scan.jq "$work/$name.json" >"$work/$name.findings" ||
    fail "$name: cannot read the report"
  echo "image-scan: $name has $parts parts"
}

# A row for an image that we do not have is dead. An image on a base of the list needs its row, or the scan
# would be silent about the biggest program in it.
check_programs() {
  local images image base program found
  images=$(ci/image-names.sh) || exit 2
  while read -r image _; do
    [[ $image == base ]] || grep -qxF -- "$image" <<<"$images" || fail "ci/image-programs: there is no image '$image'"
  done <"$work/programs"
  while read -r base program; do
    found=0
    while read -r image; do
      found=1
      grep -qE "^$image +$program +" "$work/programs" || fail "ci/image-programs: $image has no row for $program"
    done < <(awk -v base="\"target:$base\"" '/^target "/ { gsub(/"/, "", $2); name = $2 } index($0, base) { print name }' \
      deploy/images/docker-bake.hcl)
    [[ $found -eq 1 ]] || fail "ci/image-programs: no image stands on the base '$base'"
  done < <(sed -nE 's/^base +//p' "$work/programs")
}

# Prints a parts list with the programs of an image, or nothing when it has none. Bitnami writes the fourth
# number of a Java version behind a line: 25.0.5.1 is 25.0.5-1.
list_programs() { # name of the image
  local image name row more version
  while read -r image name row more; do
    if [[ $image != "$1" ]]; then continue; fi
    version=$(awk -v row="$row" '$1 == row { print $2 }' deploy/images.lock)
    [[ -n $name && -z $more && $version =~ ^([0-9]+\.[0-9]+\.[0-9]+)(\.([0-9]+))?([_-].*)?$ ]] ||
      fail "ci/image-programs: bad row of $1, or deploy/images.lock has no version of '$row'"
    version=${BASH_REMATCH[1]}${BASH_REMATCH[3]:+-${BASH_REMATCH[3]}}
    jq --null-input --arg name "$name" --arg version "$version" '"pkg:bitnami/\($name)@\($version)" as $purl
      | {"bom-ref": $purl, type: "library", $name, $version, $purl}'
  done <"$work/programs" |
    jq --slurp 'select(length > 0) | {bomFormat: "CycloneDX", specVersion: "1.6", version: 1, components: .}'
}

scan_image() { # name
  local list=$lists/$1.cdx.json programs=$work/$1-programs.cdx.json
  report "$1" "$1" image --image-src docker --scanners vuln "$1:local"
  # Without "--scanners" the list holds only the parts. Its findings would be old tomorrow.
  scanner image --image-src docker --skip-db-update --skip-java-db-update --skip-version-check \
    --disable-telemetry --format cyclonedx --output "$list" "$1:local" ||
    fail "$1: no parts list"
  jq --exit-status '.bomFormat == "CycloneDX" and (.components | length) > 0' \
    "$list" >"$work/good" || fail "$1: the parts list is empty or missing"
  list_programs "$1" >"$programs" || exit 2
  if [[ -s $programs ]]; then
    report "$1" "$1-programs" sbom "$programs"
    jq --slurpfile more "$programs" '.components += $more[0].components' "$list" >"$work/list" ||
      fail "$1: cannot add its programs"
    mv "$work/list" "$list"
  fi
  echo "image-scan: wrote build/sbom/$1.cdx.json"
}

trivy=$(ci/load-tool.sh trivy) || fail "no trivy"
mkdir "$work/empty"
sed -E '/^ *(#|$)/d' ci/image-programs >"$work/programs" || fail "cannot read ci/image-programs"
check_programs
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
      report "$name" "$name" sbom "$(realpath "$file")"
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
