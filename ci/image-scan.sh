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
#   ci/image-scan.sh foreign <file> [<second file> <third file>]
#                                   the images of other makers that we start and do not build: each row
#                                   "foreign" of ci/image-programs, by the digest of deploy/images.lock.
#                                   A finding is not red, because often only the maker can repair it. The file
#                                   gets one line for each open finding, for a public issue. The second one gets
#                                   each CRITICAL fault without a repaired version, for a person. The third one gets
#                                   "<name> <image>" for each image that was scanned to its end. ci/release-check.sh
#                                   reads all three, so a new form of a line needs a change there. An exception is
#                                   for one version, and for a program in Go also for one file
#
# A program without a package, for example Python, is a row in ci/image-programs. It is scanned and
# comes into the parts list like the other parts.
#
# Each run loads the newest database once and keeps nothing. It prints the day when the database was made, and an
# old one or one without a day is no result.
# Exit code 0: nothing blocks. 1: a finding or a bad exception. 2: the scan did not run.
# With "warn" only the findings and an old database lose their exit code. A bad exception, a database that does
# not load or has no day, a scan that stops and a missing parts list stay red.
set -euo pipefail
cd "$(dirname "$0")/.."

# The makers build both each day. The second one only gives names to JAR files, so it may be older (T).
max_hours_db=48
max_hours_java_db=168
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
    if scanner image "$1"; then break; fi
    [[ $try -lt 3 ]] || fail "cannot load the database ($1)"
    sleep "${DOCVAULT_SCAN_PAUSE:-20}"
  done
  case $1 in
    --download-db-only) check_age "the list of known faults" db "$max_hours_db" ;;
    --download-java-db-only) check_age "the list of Java names" java-db "$max_hours_java_db" ;;
    *) fail "nobody knows the age of the database ($1)" ;;
  esac
}

# Trivy also takes an old database without a word, for example when its maker or the copy that we load stands
# still. A new fault is not in it, and the scan would say "no fault".
check_age() { # name for a person, folder in the cache, max hours
  local made age
  made=$(jq --raw-output '.UpdatedAt | sub("\\.[0-9]+Z$"; "Z") | fromdate' "$work/cache/$2/metadata.json") || made=""
  [[ $made =~ ^[0-9]+$ ]] || fail "$1 does not say when it was made"
  age=$(($(date +%s) - made))
  echo "image-scan: $1 is from $(date --utc --date "@$made" +%FT%TZ)"
  # One hour, because two clocks are never equal.
  [[ $age -ge -3600 ]] || fail "$1 is from the future"
  if [[ $age -le $(($3 * 3600)) ]]; then return; fi
  [[ $mode == warn ]] || fail "$1 is older than $3 hours, so a new fault can be missing"
  echo "::warning title=Image scan::$1 is older than $3 hours. This stops a candidate and a release, not this merge"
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
    [[ $image == base || $image == foreign ]] || grep -qxF -- "$image" <<<"$images" || fail "ci/image-programs: there is no image '$image'"
  done <"$work/programs"
  while read -r base program; do
    # An empty name would fit each row below.
    [[ -n $program ]] || fail "ci/image-programs: the row of the base '$base' has no program"
    found=0
    while read -r image; do
      found=1
      grep -qE "^${image}[[:space:]]+${program}[[:space:]]+" "$work/programs" || fail "ci/image-programs: $image has no row for $program"
    done < <(awk -v base="\"target:$base\"" '/^target "/ { gsub(/"/, "", $2); name = $2 } index($0, base) { print name }' \
      deploy/images/docker-bake.hcl)
    [[ $found -eq 1 ]] || fail "ci/image-programs: no image stands on the base '$base'"
  done < <(awk '$1 == "base" { $1 = ""; sub(/^ /, ""); print }' "$work/programs")
}

# Prints a parts list with the programs of an image, or nothing when it has none. Bitnami writes the fourth
# number of a Java version behind a line: 25.0.5.1 is 25.0.5-1. And 18.7 of an
# image of another maker is 18.7.0 there. A version of ours always has three numbers.
list_programs() { # name of the image
  local image name row more version pattern='^([0-9]+\.[0-9]+)(\.[0-9]+)?(\.([0-9]+))?([_-].*)?$'
  while read -r image name row more; do
    if [[ $image != "$1" ]]; then continue; fi
    version=$(awk -v row="$row" '$1 == row { print $2 }' deploy/images.lock)
    [[ -n $name && -z $more && $version =~ $pattern && (-n ${BASH_REMATCH[2]} || $mode == foreign) ]] ||
      fail "ci/image-programs: bad row of $1, or deploy/images.lock has no version of '$row'"
    program "$name" "${BASH_REMATCH[1]}${BASH_REMATCH[2]:-.0}${BASH_REMATCH[4]:+-${BASH_REMATCH[4]}}"
  done <"$work/programs" | as_list
}

program() { # name, version
  jq --null-input --arg name "$1" --arg version "$2" '"pkg:bitnami/\($name)@\($version)" as $purl
    | {"bom-ref": $purl, type: "library", $name, $version, $purl}'
}
as_list() { jq --slurp 'select(length > 0) | {bomFormat: "CycloneDX", specVersion: "1.6", version: 1, components: .}'; }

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

scan_foreign() { # name in deploy/images.lock, name of its program or "-", an old version with a known fault
  local image programs=$work/$1-programs.cdx.json planted=$work/planted-$1
  image=$(awk -v name="$1" '$1 == name { print $3 }' deploy/images.lock)
  report "$1" "$1" image --image-src docker --scanners vuln "$image"
  if [[ $2 == - ]]; then
    echo "image-scan: $1 has no program in the list, so only its packages are scanned"
    echo "$1 $image" >>"$work/scanned"
    return
  fi
  # Without this, a program with a new name in the database would look like a program without a fault.
  program "$2" "$3" | as_list >"$planted.cdx.json"
  report "$1" "planted-$1" sbom "$planted.cdx.json"
  jq --exit-status 'any(.blocks)' "$planted.findings" >"$work/good" || fail "$1: the planted old version $3 of $2 is not found"
  rm "$planted.findings"
  list_programs "$1" >"$programs" || exit 2
  report "$1" "$1-programs" sbom "$programs"
  echo "$1 $image" >>"$work/scanned"
}

# The findings without an exception, CRITICAL first. A name of a maker stands in the marks for code, so it can
# never call a person, and each unknown character is "_". GitHub takes 65536 characters, so a longer text is cut.
write_open() { # file
  jq --raw-output --rawfile result "$work/result" --rawfile images deploy/images.lock '
    ($result | split("\n")) as $red
    | ($images | split("\n") | map(split(" ") | {key: .[0], value: .[1]}) | map(select(.value)) | from_entries) as $version
    | def is_open: "RED  \(.where): \(.text)" as $line | any($red[]; . == $line);
      def is_accepted: "ok   \(.where): \(.text). Exception until " as $line | any($red[]; startswith($line));
    if all(.[]; is_open or is_accepted) then . else error("a finding is not in the result") end
    | map(select(is_open))
    | map((if .text | test(", CRITICAL, ") then "CRITICAL" else "HIGH" end) as $level
      | "\($level) in `\(.where) \($version[.where])`: `\(.text | gsub("[^A-Za-z0-9 .,:()_/~@+-]"; "_") | .[:400])`")
    | unique
    | . as $all
    | reduce .[] as $line ({lines: [], size: 0}; .size += ($line | length) + 3
        | if .size <= 60000 then .lines += [$line] else . end)
    | .lines + (if (.lines | length) < ($all | length)
        then ["\(($all | length) - (.lines | length)) more lines are missing here. The log of the run has all of them"]
        else [] end)
    | .[]' "$work/blocking" >"$1" || fail "cannot write the open findings"
}

# Nobody can repair these today, so they need no exception and stop nothing.
write_unrepaired() { # file
  jq --raw-output --rawfile images deploy/images.lock '
    ($images | split("\n") | map(split(" ") | {key: .[0], value: .[1]}) | map(select(.value)) | from_entries) as $version
    | map(select((.blocks | not) and (.text | test(", CRITICAL, no fixed version$")))
      | "CRITICAL in `\(.where) \($version[.where])`: `\(.text | gsub("[^A-Za-z0-9 .,:()_/~@+-]"; "_") | .[:400])`")
    | unique | .[]' "$work/all" >"$1" || fail "cannot write the faults without a repair"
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
  foreign)
    [[ $# -eq 2 || $# -eq 4 ]] || fail "usage: $0 foreign <file> [<second file> <third file>]"
    exceptions=ci/exceptions/foreign-images.yaml
    # As in T-ARC-49: a tab or a space before the word changes nothing.
    awk '$1 == "foreign" { $1 = ""; sub(/^ /, ""); print }' "$work/programs" >"$work/foreign"
    names=$(cut -d ' ' -f 1 "$work/foreign")
    [[ -n $names ]] || fail "ci/image-programs has no row 'foreign'"
    # A forgotten program would make the scan smaller, and nobody would see it.
    awk '!(NF == 2 && $2 == "-" || NF == 3 && $2 != "-" && $3 ~ /^[0-9][0-9.]*$/) { exit 1 }' "$work/foreign" ||
      fail "ci/image-programs: a row 'foreign' needs a program and its old version, or only '-'"
    awk '{ print $1, $2, $1 }' "$work/foreign" >"$work/programs"
    # shellcheck disable=SC2086 # Each name is one word.
    ci/foreign-images.sh $names || fail "an image did not load"
    load --download-db-only
    load --download-java-db-only
    while read -r name program old; do scan_foreign "$name" "$program" "$old" </dev/null; done <"$work/foreign"
    ;;
  *) fail "usage: $0 [warn|sbom <file>...|foreign <file> [<second file> <third file>]]" ;;
esac

cat "$work"/*.findings | jq --slurp 'add' >"$work/all"
# A wide exception would also accept the fault in another version or file, so there it fits nothing.
jq --arg mode "$mode" 'map(select(.blocks) | if $mode == "foreign" then .ids = [.narrow] else . end)' "$work/all" >"$work/blocking"
jq --raw-output '.[] | select(.blocks | not) | "note \(.where): \(.text)"' "$work/all"
code=0
ci/check-exceptions.sh "$exceptions" "$work/blocking" >"$work/result" || code=$?
cat "$work/result"
summary="$(wc -w <<<"$names") images, $(jq length "$work/blocking") blocking findings"
echo "image-scan: $summary"
if [[ $mode == foreign ]]; then
  write_open "$2"
  if [[ $# -eq 4 ]]; then
    write_unrepaired "$3"
    cp "$work/scanned" "$4"
  fi
  echo "image-scan: $(wc -l <"$2") lines for the issue"
  # Only a bad exception is red.
  if [[ $code -le 1 ]] && ! grep -qF "RED  $exceptions: " "$work/result"; then exit 0; fi
  echo "image-scan: an ID in $exceptions has the form <ID>@<version>, and <ID>@<version>@<file> for a program in Go"
  exit "$code"
fi
if [[ $mode == warn && $code -eq 1 ]] && ! grep -qF "RED  $exceptions: " "$work/result"; then
  # GitHub shows this line on the page of the run.
  echo "::warning title=Image scan::$summary. They stop a candidate and a release, not this merge"
  exit 0
fi
exit "$code"
