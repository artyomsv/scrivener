#!/usr/bin/env bash
# Compares the packages of the system in our images with ci/licences/system: everybody can load the
# images, so each foreign part must permit that (part 11, section 9.6, rule 3). It knows the packages
# of Alpine (apk) and of Debian (deb).
#
#   ci/image-licences.sh        reads build/sbom/*.cdx.json, which ci/image-scan.sh writes
#   ci/image-licences.sh warn   the same for a merge: a finding is only a warning
#
# It prints each part with its licence and our answer. The libraries of Java, npm and Python are not
# here: ci/licence-check.sh reads them from the lock files. A loose file ("file:") is only printed,
# because the lists do not have it.
# Exit code 0: each part may be public. 1: a finding. 2: the check did not run.
set -euo pipefail
cd "$(dirname "$0")/.."

rows=ci/licences/system
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "image-licences: $1" >&2
  exit 2
}

mode=${1:-red}
[[ $# -le 1 && $mode =~ ^(red|warn)$ ]] || fail "usage: $0 [warn]"

sed -E '/^ *(#|$)/d' "$rows" | jq --raw-input '[splits("  +")]
  | if length == 4 and (.[2] | IN("yes", "source", "unclear")) then {name: .[0], licence: .[1], answer: .[2], note: .[3]}
    else error("a bad row: \(.)") end' | jq --slurp . >"$work/rows" || fail "cannot read $rows"

names=$(ci/image-names.sh) || exit 2
for name in $names; do
  list=build/sbom/$name.cdx.json
  [[ -s $list ]] || fail "$list is missing, start ci/image-scan.sh first"
  jq --arg image "$name" '.components[] | select(.purl // "" | test("^pkg:(apk|deb)/"))
    | {$image, name, version, licence: ([.licenses[]?.license | .name // .id] | join(" ; ") | if . == "" then "(none)" else . end)}' "$list" >"$work/$name" ||
    fail "cannot read $list"
  # An image without one package was not understood.
  [[ -s $work/$name ]] || fail "$list has no package of the system"
  cat "$work/$name"
done | jq --slurp . >"$work/parts" || exit 2

jq --raw-output --slurpfile rows "$work/rows" '
  def open: if .answer == "source" then "we must also give its source code" + (if .note == "-" then "" else ". \(.note)" end) else "not clear. \(.note)" end;
  . as $parts | $rows[0] as $rows
  | ($rows | map({key: "\(.name)  \(.licence)", value: .}) | from_entries) as $known
  | ($parts[] | "\(.name)  \(.licence)" as $key | $known[$key] as $row
      | if $row == null then "RED  \(.image): \(.name) \(.version), \(.licence): no row in ci/licences/system"
        elif $row.answer == "yes" then "yes  \(.image): \(.name) \(.version), \(.licence)"
        else "RED  \(.image): \(.name) \(.version), \(.licence): \($row | open)" end),
    ($rows[] | select(.name | startswith("file:"))
      | if .answer == "yes" then "yes  \(.name), \(.licence)" else "RED  \(.name), \(.licence): \(open)" end),
    ($rows[] | select(.name | startswith("file:") | not) | "\(.name)  \(.licence)"
      | select(IN($parts[] | "\(.name)  \(.licence)") | not) | "RED  no image needs the row \(.)")
' "$work/parts" >"$work/result" || fail "cannot compare the licences"

sort -u "$work/result"
found=$(grep -c '^RED' "$work/result" || true)
echo "image-licences: $(jq length "$work/parts") packages in the images, $found findings"
[[ $found -gt 0 ]] || exit 0
[[ $mode == red ]] || {
  echo "::warning title=Licences::$found parts of the images may not be public yet"
  exit 0
}
exit 1
