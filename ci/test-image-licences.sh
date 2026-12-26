#!/usr/bin/env bash
# Tests ci/image-licences.sh in a small folder with made parts lists. Needs jq.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tree=$work/tree
cases=0
red=0
out=""

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

check() { # title, exit code, text that the output must hold, word for the script...
  local title=$1 wanted=$2 text=$3 code=0
  shift 3
  out=$("$tree/ci/image-licences.sh" "$@" 2>&1) || code=$?
  same "$title" "exit $wanted" "exit $code"
  same "$title: names it" yes "$(grep -qF -- "$text" <<<"$out" && echo yes || echo "$out")"
}

kind=apk/alpine
list() { # image, name and licence of a package... The variable "kind" is that of the packages
  local image=$1
  shift
  jq --null-input --arg kind "$kind" '{bomFormat: "CycloneDX", components: ([{name: "alpine", version: "0"},
    {name: "TEST-library", version: "0", purl: "pkg:maven/TEST/TEST@0"}]
    + [$ARGS.positional as $all | range(0; $all | length; 2) | $all[.:. + 2] | {name: .[0], version: "0", purl: "pkg:\($kind)/\(.[0])@0",
      licenses: [.[1] | splits(" ; ") | {license: {name: .}}]}])}' --args "$@" >"$tree/build/sbom/$image.cdx.json"
}

rows() { # row...
  printf '# TEST\n\n' >"$tree/ci/licences/system"
  printf '%s\n' "$@" >>"$tree/ci/licences/system"
}

mkdir -p "$tree/ci/licences" "$tree/deploy/images" "$tree/build/sbom"
cp ci/image-licences.sh ci/image-names.sh "$tree/ci/"
printf 'target "%s" {\n}\n' _image base-test test-a test-b >"$tree/deploy/images/docker-bake.hcl"

good=("TEST-free   MIT              yes     -" "TEST-two  MIT ; 0BSD  yes  -" "file:/TEST  MIT  yes  TEST note")
list test-a TEST-free MIT
list test-b TEST-free MIT TEST-two "MIT ; 0BSD"
rows "${good[@]}"
check "each part has a row" 0 "3 packages in the images, 0 findings"
check "a part with two licences" 0 "yes  test-b: TEST-two 0, MIT ; 0BSD"
check "a loose file is in the list" 0 "yes  file:/TEST, MIT"

list test-a TEST-free MIT TEST-new MIT
check "a new package" 1 "RED  test-a: TEST-new 0, MIT: no row"
check "a new package at a merge" 0 "::warning title=Licences::1 parts" warn
list test-a TEST-free GPL-3.0-only
check "a changed licence" 1 "RED  test-a: TEST-free 0, GPL-3.0-only: no row"
list test-a TEST-free ""
check "a package without a licence" 1 "RED  test-a: TEST-free 0, (none): no row"
rows "${good[@]}" "TEST-free  (none)  unclear  TEST reason"
check "a package without a licence that has a row" 1 "RED  test-a: TEST-free 0, (none): not clear. TEST reason"
rows "${good[@]}" "TEST-free  GPL-2.0-only  source  Nobody has decided about: TEST"
list test-a TEST-free GPL-2.0-only
check "a package with its source code, and an open question" 1 \
  "TEST-free 0, GPL-2.0-only: we must also give its source code. Nobody has decided about: TEST"
rows "${good[@]}"
list test-a TEST-free MIT

kind=deb/debian
list test-a TEST-free MIT
check "an image with only packages of Debian" 0 "yes  test-a: TEST-free 0, MIT"
check "the packages of both systems count" 0 "3 packages in the images, 0 findings"
list test-a TEST-free MIT TEST-deb GPL-2.0-only
check "a new package of Debian" 1 "RED  test-a: TEST-deb 0, GPL-2.0-only: no row"
check "a new package of Debian at a merge" 0 "::warning title=Licences::1 parts" warn
kind=TEST/TEST
list test-a TEST-free MIT
check "an image with packages of an unknown system" 2 "has no package of the system" warn
kind=apk/alpine
list test-a TEST-free MIT

rows "${good[@]}" "TEST-old  MIT  yes  -"
check "a row that no image needs" 1 "RED  no image needs the row TEST-old"
rows "TEST-free  MIT  unclear  TEST reason" "${good[1]}"
check "a licence that is not clear" 1 "RED  test-a: TEST-free 0, MIT: not clear. TEST reason"
rows "TEST-free  MIT  source  -" "${good[1]}"
check "a part that needs its source code" 1 "RED  test-a: TEST-free 0, MIT: we must also give its source code"
rows "${good[@]}" "file:/TEST-c  TEST  source  -"
check "a loose file that needs its source code" 1 "RED  file:/TEST-c, TEST: we must also give"
rows "${good[@]}" "file:/TEST-b  TEST  unclear  -"
check "a loose file that is not clear" 1 "RED  file:/TEST-b"

rows "TEST-free  MIT  perhaps  -"
check "a wrong answer" 2 "cannot read ci/licences/system"
rows "TEST-free  MIT"
check "a row with two columns" 2 "cannot read ci/licences/system" warn
rows "${good[@]}"
list test-a
check "a list without a package" 2 "has no package of the system" warn
rm "$tree/build/sbom/test-a.cdx.json"
check "a missing list" 2 "test-a.cdx.json is missing" warn
check "a wrong word" 2 "usage:" TEST

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
