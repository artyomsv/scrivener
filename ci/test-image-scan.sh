#!/usr/bin/env bash
# Tests ci/image-scan.sh in a small folder. A small program stands for Trivy and gives planted
# answers. The last cases ask the real Trivy about a made image with old parts, about its parts list, and
# about old programs that have no package. Needs Docker with buildx, jq and zip for them.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
image=test-old:local
clean_up() {
  docker image rm --force "$image" test-nginx:local test-programs:local >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT
root=$PWD
tree=$work/tree
exceptions=$tree/ci/exceptions/images.yaml
export DOCVAULT_SCAN_PAUSE=0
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

holds() { # title, text that the output must hold...
  local title=$1 text
  shift
  for text in "$@"; do
    if grep -qF -- "$text" <<<"$out"; then
      same "$title: names it" "$text" "$text"
    else
      same "$title: names it" "$text" "$out"
    fi
  done
}

scan() { # title, exit code, words for the script. Sets "out"
  local title=$1 wanted=$2 code=0
  shift 2
  : >"$work/calls"
  out=$("$tree/ci/image-scan.sh" "$@" 2>&1) || code=$?
  same "$title" "exit $wanted" "exit $code"
  [[ $wanted -eq $code ]] || echo "$out"
}

bake() { # name...
  printf 'target "%s" {\n}\n' _image base-test "$@" >"$tree/deploy/images/docker-bake.hcl"
}

answer() { # name of the image, severity, fixed version
  jq --null-input --arg severity "$2" --arg fixed "$3" '
    {Results: [{Target: "TEST", Packages: [{Name: "TEST-part"}, {Name: "TEST-other"}],
      Vulnerabilities: (if $severity == "" then null else [{VulnerabilityID: "TEST-ADVISORY-0000",
        PkgName: "TEST-part", InstalledVersion: "0.0.1", Severity: $severity}
        + (if $fixed == "" then {} else {FixedVersion: $fixed} end)] end)}]}' >"$work/$1.answer"
}

# The file that Trivy writes beside a database. "DownloadedAt" is always now, also for an old one.
made() { # db or java-db, hours ago
  jq --null-input --arg made "$(date --utc --date "$2 hours ago" +%FT%T.123456789Z)" --arg now "$(date --utc +%FT%TZ)" \
    '{Version: 2, NextUpdate: $now, UpdatedAt: $made, DownloadedAt: $now}' >"$work/$1.json"
}

exception() { # name of the image, days from now, ID
  printf -- '- id: %s\n  where: "%s"\n  reason: TEST-reason\n  until: %s\n' \
    "${3:-TEST-ADVISORY-0000}" "$1" "$(date --utc --date "$2 days" +%F)" >"$exceptions"
}

mkdir -p "$tree/ci/exceptions" "$tree/deploy/images"
cp ci/{image-scan.sh,image-scan.jq,image-names.sh,check-exceptions.sh} "$tree/ci"
cat >"$tree/ci/load-tool.sh" <<STUB
#!/usr/bin/env bash
if [[ \$1 == trivy ]]; then echo "$work/trivy"; else "$root/ci/load-tool.sh" "\$1"; fi
STUB
cat >"$work/trivy" <<STUB
#!/usr/bin/env bash
echo "\$*" >>"$work/calls"
if [[ \$* == *--download-* ]]; then
  folder=db
  if [[ \$* == *--download-java-db-only* ]]; then folder=java-db; fi
  while [[ \$1 != --cache-dir ]]; do shift; done
  mkdir -p "\$2/\$folder"
  if [[ -f $work/\$folder.json ]]; then cp "$work/\$folder.json" "\$2/\$folder/metadata.json"; fi
  exit "\$(cat "$work/load-code")"
fi
name=\$(grep -oE '[a-z-]+(:local|@sha256|\.cdx\.json)' <<<"\$*" | tail -n 1)
if [[ \$name == test-f-programs.cdx.json ]]; then cp "\$2" "$work/last-programs"; fi
while [[ \$1 != --output ]]; do shift; done
if [[ \$name == *:local && \$(tail -n 1 "$work/calls") == *cyclonedx* ]]; then
  cp "$work/list" "\$2"
else
  name=\${name%:local}
  name=\${name%@sha256}
  cp "$work/\${name%.cdx.json}.answer" "\$2"
fi
exit "\$(cat "$work/code")"
STUB
chmod +x "$tree/ci/load-tool.sh" "$work/trivy"
echo "# TEST" >"$tree/ci/image-programs"
echo 0 >"$work/code"
echo 0 >"$work/load-code"
made db 1
made java-db 1
echo "[]" >"$exceptions"
echo '{"bomFormat": "CycloneDX", "components": [{"name": "TEST-part"}]}' >"$work/list"
bake test-a test-b
answer test-a "" ""
answer test-b "" ""

scan "two images without a fault" 0
holds "two images without a fault" "test-a has 2 parts" "image-scan: 2 images, 0 blocking findings"
same "one list for each image" "test-a.cdx.json test-b.cdx.json" \
  "$(cd "$tree/build/sbom" && printf '%s\n' * | paste -sd ' ')"
same "each database is loaded once" "1 1" \
  "$(grep -c -- --download-db-only "$work/calls") $(grep -c -- --download-java-db-only "$work/calls")"
same "no scan loads a database or looks into a registry" 0 \
  "$(grep -v -- --download- "$work/calls" | grep -cvE -- '--image-src docker .*--skip-db-update --skip-java-db-update' || true)"
touch "$tree/build/sbom/TEST-old.cdx.json"
scan "a second run" 0
same "a second run deletes an old list" 2 "$(find "$tree/build/sbom" -type f | wc -l)"

answer test-b HIGH 0.0.2
scan "HIGH with a fixed version" 1
holds "HIGH with a fixed version" "RED  test-b: TEST-part 0.0.1: TEST-ADVISORY-0000, HIGH, fixed in 0.0.2" \
  "image-scan: 2 images, 1 blocking findings"
same "the lists of all images are there also after a finding" 2 "$(find "$tree/build/sbom" -type f | wc -l)"
exception test-b 90
scan "the same with an exception" 0
holds "the same with an exception" "Exception until"
exception test-b -1
scan "the same with an exception past its date" 1
holds "the same with an exception past its date" "ended on"
exception test-b 90
sed -i 's/ADVISORY-0000/&@0.0.1/' "$exceptions"
scan "an exception for this version" 0
sed -i 's/@0.0.1/@0.0.0/' "$exceptions"
scan "an exception for another version" 1
holds "an exception for another version" "RED  test-b:" "the scan does not find this"
exception test-a 90
scan "an exception for another image" 1
holds "an exception for another image" "RED  test-b:" "the scan does not find this"
scan "a warning does not hide a bad exception" 1 warn
echo "[]" >"$exceptions"
scan "a finding is only a warning for a merge" 0 warn
holds "a finding is only a warning for a merge" "RED  test-b:" "::warning title=Image scan::2 images, 1 blocking findings"

answer test-b CRITICAL 0.0.2
scan "CRITICAL with a fixed version" 1
answer test-b CRITICAL ""
scan "CRITICAL without a fixed version" 0
holds "CRITICAL without a fixed version" "note test-b: TEST-part 0.0.1" "no fixed version"
answer test-b MEDIUM 0.0.2
scan "MEDIUM" 0
holds "MEDIUM" "note test-b:"

answer test-b HIGH 0.0.2
cp "$work/list" "$work/test-b.cdx.json"
scan "a parts list" 1 sbom "$work/test-b.cdx.json"
holds "a parts list" "RED  test-b:" "image-scan: 1 images"
same "a parts list needs one database" 1 "$(grep -c -- --download- "$work/calls")"
scan "no parts list" 2 sbom
scan "a parts list that is not there" 2 sbom "$work/test-c.cdx.json"
scan "the same parts list two times" 2 sbom "$work/test-b.cdx.json" "$work/test-b.cdx.json"
scan "a wrong word" 2 TEST

# A program without a package.
answer test-b "" ""
answer test-b-programs HIGH 0.0.2
printf 'test-b  TEST-program  TEST-row\n' >"$tree/ci/image-programs"
echo 'TEST-row 0.0.1.2_3-TEST TEST' >"$tree/deploy/images.lock"
scan "a program without a package" 1
holds "a program without a package" "RED  test-b: TEST-part 0.0.1" "image-scan: 2 images, 1 blocking findings"
same "the program is in the parts list of its image" "TEST-part pkg:bitnami/TEST-program@0.0.1-2" \
  "$(jq --raw-output '[.components[] | .purl // .name] | join(" ")' "$tree/build/sbom/test-b.cdx.json")"
same "the program is not in the list of another image" 1 "$(jq '.components | length' "$tree/build/sbom/test-a.cdx.json")"
echo 'TEST-row 0.1-TEST TEST' >"$tree/deploy/images.lock"
scan "a program of ours with a version of two numbers" 2 warn
echo 'TEST-other 0.0.1 TEST' >"$tree/deploy/images.lock"
scan "a program without a version" 2 warn
holds "a program without a version" "no version of 'TEST-row'"
echo 'test-c  TEST-program  TEST-row' >"$tree/ci/image-programs"
scan "a program of an image that is not there" 2 warn
holds "a program of an image that is not there" "there is no image 'test-c'"
rm "$tree/ci/image-programs"
scan "no list of the programs" 2 warn
holds "no list of the programs" "cannot read ci/image-programs"
# The names of the bases are those of our own list.
same "our list knows the bases with a program" "base-jre java docproc-base python" \
  "$(sed -nE 's/^base +//p' ci/image-programs | xargs)"
for row in "base-jre java" "docproc-base python"; do
  base=${row% *}
  bake test-a
  printf 'target "test-b" {\n  contexts = { %s = "target:%s" }\n}\n' "$base" "$base" >>"$tree/deploy/images/docker-bake.hcl"
  printf 'base  %s\ntest-b  TEST-other  TEST-row\n' "$row" >"$tree/ci/image-programs"
  scan "an image on $base without its row" 2 warn
  holds "an image on $base without its row" "test-b has no row for ${row#* }"
  printf 'base  %s\ntest-b  TEST-other  TEST-row\n' "$base" >"$tree/ci/image-programs"
  scan "a row of $base without a program" 2 warn
  holds "a row of $base without a program" "the row of the base '$base' has no program"
  # A tab is as good as a space. Else nobody would look at the row.
  printf 'base\t%s\t%s\ntest-b\tTEST-other\tTEST-row\n' "$base" "${row#* }" >"$tree/ci/image-programs"
  scan "a row of $base with tabs" 2 warn
  holds "a row of $base with tabs" "test-b has no row for ${row#* }"
  # As it was before: the row is dropped, and the scan goes on without a word.
  sed -i "s/^  done < <(awk '\$1 == \"base\".*/  done < <(sed -nE 's|^base +||p' \"\$work\/programs\")/" "$tree/ci/image-scan.sh"
  same "planted fault: a row of $base that is read only with spaces" "changed" \
    "$(cmp -s ci/image-scan.sh "$tree/ci/image-scan.sh" && echo equal || echo changed)"
  out=$("$tree/ci/image-scan.sh" warn 2>&1) || true
  same "planted fault: a row of $base that is read only with spaces is dropped in silence" "goes on, says nothing" \
    "$(grep -qF "image-scan: test-a has " <<<"$out" && echo "goes on"), $(grep -qF "has no row" <<<"$out" && echo "names it" || echo "says nothing")"
  cp ci/image-scan.sh "$tree/ci/image-scan.sh"
  bake test-a test-b
  scan "$base without an image" 2 warn
  holds "$base without an image" "no image stands on the base '$base'"
done
bake test-a test-b
echo "# TEST" >"$tree/ci/image-programs"

# The images of other makers.
foreign=$tree/ci/exceptions/foreign-images.yaml
open=$work/open
digest=test.example/test-f@sha256:$(printf '%064d' 0)
printf 'foreign  test-f  TEST-program  0.0.0\n' >"$tree/ci/image-programs"
printf 'test-f 0.1-TEST %s\n' "$digest" >"$tree/deploy/images.lock"
# shellcheck disable=SC2016 # Text of the stand-in.
printf '#!/usr/bin/env bash\necho "$*" >"%s"\nexit "$(cat "%s")"\n' "$work/loaded" "$work/pull-code" >"$tree/ci/foreign-images.sh"
chmod +x "$tree/ci/foreign-images.sh"
echo 0 >"$work/pull-code"
echo "[]" >"$foreign"
answer planted-test-f HIGH 0.0.1
answer test-f "" ""
answer test-f-programs "" ""
scan "a foreign image without a fault" 0 foreign "$open"
same "a foreign image without a fault: nothing for the issue" "" "$(<"$open")"
same "a foreign image is loaded and scanned by its digest" "test-f 1" "$(<"$work/loaded") $(grep -c -- "--image-src docker .*$digest" "$work/calls")"
same "a program of a foreign image has the version of the image, in three parts" "TEST-program 0.1.0" \
  "$(jq --raw-output '.components[] | "\(.name) \(.version)"' "$work/last-programs")"
answer test-f HIGH 0.0.2
answer test-f-programs CRITICAL 0.0.2
scan "a finding in a foreign image is not red" 0 foreign "$open"
finding="\`TEST-part 0.0.1: TEST-ADVISORY-0000,"
same "CRITICAL comes first in the issue" \
  "CRITICAL in \`test-f 0.1-TEST\`: $finding CRITICAL, fixed in 0.0.2\`|HIGH in \`test-f 0.1-TEST\`: $finding HIGH, fixed in 0.0.2\`" \
  "$(paste -sd '|' "$open")"
answer test-f CRITICAL ""
scan "a CRITICAL fault without a repair" 0 foreign "$open" "$work/unrepaired" "$work/scanned"
same "a CRITICAL fault without a repair is only in the second file" \
  "CRITICAL in \`test-f 0.1-TEST\`: \`TEST-part 0.0.1: TEST-ADVISORY-0000, CRITICAL, no fixed version\`, 1 0" \
  "$(cat "$work/unrepaired"), $(wc -l <"$open") $(grep -c 'no fixed version' "$open" || true)"
answer test-f HIGH ""
same "the third file names each scanned image with its digest" "test-f $digest" "$(<"$work/scanned")"
scan "a HIGH fault without a repair" 0 foreign "$open" "$work/unrepaired" "$work/scanned"
same "a HIGH fault without a repair is in no file" "0 1" "$(wc -l <"$work/unrepaired") $(wc -l <"$open")"
answer test-f HIGH 0.0.2
exceptions=$foreign
narrow=TEST-ADVISORY-0000@0.0.1
exception test-f 90 $narrow
scan "an accepted fault" 0 foreign "$open"
same "an accepted fault is not in the issue" "" "$(<"$open")"
exception test-f 90
scan "an exception without a version is too wide for a foreign image" 1 foreign "$open"
holds "an exception without a version is too wide for a foreign image" "the scan does not find this" "has the form <ID>@<version>"
same "an exception that is too wide accepts nothing" 1 "$(grep -c '^CRITICAL' "$open")"
exception test-f -1 $narrow
scan "an accepted fault past its date is red" 1 foreign "$open"
holds "an accepted fault past its date is red" "ended on"
answer test-f "" ""
answer test-f-programs "" ""
exception test-f 90 $narrow
scan "an accepted fault that is repaired is red" 1 foreign "$open"
echo "- TEST" >"$foreign"
scan "a bad exception for a foreign image is red" 1 foreign "$open"
echo "TEST: [" >"$foreign"
scan "exceptions that nobody can read are red" 2 foreign "$open"
echo "[]" >"$foreign"
# A program in Go: the exception is for one fault, one version and one file.
go_answer() { # name of the image, version of the part, file...
  answer "$1" CRITICAL 0.0.9
  jq --arg version "$2" '.Results[0].Vulnerabilities[0].InstalledVersion = $version
    | .Results |= [.[0] | .Type = "gobinary" | .Target = $ARGS.positional[]]' "$work/$1.answer" --args "${@:3}" >"$work/go"
  mv "$work/go" "$work/$1.answer"
}
go_answer test-f 0.0.1 TEST/one TEST/two
exception test-f 90 $narrow@TEST/one
scan "an accepted fault of one program" 0 foreign "$open"
same "the same fault in another program of the image is open" \
  "CRITICAL in \`test-f 0.1-TEST\`: \`TEST-part 0.0.1 in TEST/two: TEST-ADVISORY-0000, CRITICAL, fixed in 0.0.9\`" "$(<"$open")"
go_answer test-f 0.0.1 TEST/one
for id in TEST-ADVISORY-0000 "$narrow" "$narrow@TEST/other" "$narrow@TEST" TEST-ADVISORY-0000@0.0.2@TEST/one TEST-ADVISORY-0001@0.0.1@TEST/one; do
  exception test-f 90 "$id"
  scan "an exception that is not for this fault, version and file is red: $id" 1 foreign "$open"
  same "an exception that is not for this fault, version and file accepts nothing: $id" 1 "$(grep -c '^CRITICAL' "$open")"
done
exception test-f -1 $narrow@TEST/one
scan "an accepted fault of one program past its date is red" 1 foreign "$open"
exception test-f 90 $narrow@TEST/one
# A second image with the same program, and nothing may look only at the first one.
printf 'foreign  test-f  -\nforeign  test-g  -\n' >"$tree/ci/image-programs"
printf 'test-g 0.2-TEST %s\n' "${digest/test-f/test-g}" >>"$tree/deploy/images.lock"
cp "$work/test-f.answer" "$work/test-g.answer"
scan "the same program in another image" 0 foreign "$open" "$work/unrepaired" "$work/scanned"
same "the same program in another image is open" \
  "CRITICAL in \`test-g 0.2-TEST\`: \`TEST-part 0.0.1 in TEST/one: TEST-ADVISORY-0000, CRITICAL, fixed in 0.0.9\`" "$(<"$open")"
same "each of two images was scanned" "test-f test-g" "$(cut -d ' ' -f 1 "$work/scanned" | xargs)"
rm "$work/scanned" "$work/test-g.answer"
scan "the scan of the second image stops" 2 foreign "$open" "$work/unrepaired" "$work/scanned"
same "a scan that stops names no image" no "$([[ -e $work/scanned ]] && echo yes || echo no)"
sed -i '/^test-g /d' "$tree/deploy/images.lock"
printf 'foreign  test-f  TEST-program  0.0.0\n' >"$tree/ci/image-programs"
echo "[]" >"$foreign"
answer test-f HIGH '0.0.2 @TEST-person\`<TEST>'
scan "a text with foreign signs" 0 foreign "$open"
same "a text with foreign signs cannot leave the marks for code" 4 "$(tr -cd '\140' <"$open" | wc -c)"
answer test-f HIGH $'0.0.2\n::error::TEST'
scan "a text with a line break" 0 foreign "$open"
same "a text with a line break is one line" "1 0" "$(wc -l <"$open") $(grep -c '^::' <<<"$out" || true)"
jq '.Results[0].Vulnerabilities = [range(1000) as $n | .Results[0].Vulnerabilities[0] | .VulnerabilityID = "TEST-\($n)"]' \
  "$work/test-f.answer" >"$work/many"
mv "$work/many" "$work/test-f.answer"
scan "more findings than an issue can hold" 0 foreign "$open"
same "a long text is cut and says how many lines are missing" "yes 1000" \
  "$([[ $(wc -c <"$open") -lt 65000 ]] && echo yes) $(tail -n 1 "$open" | awk -v lines="$(wc -l <"$open")" '/more lines are missing/ { print $1 + lines - 1 }')"
answer test-f HIGH 0.0.2
printf 'foreign  test-f  -\n' >"$tree/ci/image-programs"
scan "a foreign image without a program in the list" 0 foreign "$open"
holds "a foreign image without a program in the list" "test-f has no program in the list" "1 lines for the issue"
printf '  foreign\ttest-f\t-\n' >"$tree/ci/image-programs"
scan "a row with tabs and a space before it" 0 foreign "$open"
holds "a row with tabs and a space before it" "test-f has no program in the list"
for row in "test-f" "test-f  TEST-program" "test-f  -  0.0.0" "test-f  0.0.0" "test-f  TEST-program  0.0.0  TEST"; do
  echo "foreign  $row" >"$tree/ci/image-programs"
  scan "a row that is not whole is red: $row" 2 foreign "$open"
  holds "a row that is not whole is red: $row" "needs a program and its old version"
done
printf 'foreign  test-f  TEST-program  0.0.0\n' >"$tree/ci/image-programs"
answer planted-test-f "" ""
scan "a planted old version that is not found is red" 2 foreign "$open"
holds "a planted old version that is not found is red" "test-f: the planted old version 0.0.0 of TEST-program is not found"
answer planted-test-f HIGH 0.0.1
# The age of the databases. Nothing else is wrong here, so only the date can stop the scan.
echo "[]" >"$foreign"
answer test-b "" ""
cp "$work/list" "$work/test-b.cdx.json"
foreign_scan=(foreign "$open" "$work/unrepaired" "$work/scanned")
made db 47
made java-db 167
scan "two databases that are just new enough" 0 "${foreign_scan[@]}"
holds "two databases that are just new enough" "the list of known faults is from $(jq --raw-output '.UpdatedAt[:19]' "$work/db.json")Z" \
  "the list of Java names is from $(jq --raw-output '.UpdatedAt[:19]' "$work/java-db.json")Z"
made java-db 1
made db 49
rm -f "$work/scanned"
scan "an old list of faults is no result" 2 "${foreign_scan[@]}"
holds "an old list of faults is no result" "the list of known faults is older than 48 hours"
same "an old list of faults: no image was scanned" "no 0" \
  "$([[ -e $work/scanned ]] && echo yes || echo no) $(grep -vc -- --download- "$work/calls" || true)"
scan "an old list of faults for a parts list" 2 sbom "$work/test-b.cdx.json"
scan "an old list of faults for our images" 2
scan "an old list of faults is only a warning for a merge" 0 warn
holds "an old list of faults is only a warning for a merge" "::warning title=Image scan::the list of known faults is older than 48 hours"
made db 1
made java-db 169
scan "an old list of Java names is no result" 2 "${foreign_scan[@]}"
holds "an old list of Java names is no result" "the list of Java names is older than 168 hours"
scan "an old list of Java names for our images" 2
scan "a parts list needs no list of Java names" 0 sbom "$work/test-b.cdx.json"
made java-db 1
for list in db java-db; do
  rm "$work/$list.json"
  scan "$list without a date file" 2 "${foreign_scan[@]}"
  holds "$list without a date file" "does not say when it was made"
  scan "a warning does not hide $list without a date file" 2 warn
  for text in "" '{}' '{"UpdatedAt": null}' '{"UpdatedAt": 0}' '{"UpdatedAt": "TEST"}' '{"UpdatedAt": ""}' TEST; do
    echo "$text" >"$work/$list.json"
    scan "$list with a date that nobody can read: '$text'" 2 "${foreign_scan[@]}"
    holds "$list with a date that nobody can read: '$text'" "does not say when it was made"
  done
  echo '{"UpdatedAt": "0001-01-01T00:00:00Z"}' >"$work/$list.json"
  scan "$list with the empty date of Go" 2 "${foreign_scan[@]}"
  made $list -48
  scan "$list from the future" 2 "${foreign_scan[@]}"
  holds "$list from the future" "is from the future"
  made $list 1
done
# As it was before, and with the date that is always new.
made db 240
for fault in 's/^    --download-db-only) check_age .*/    --download-db-only) ;;/' 's/\.UpdatedAt |/.DownloadedAt |/'; do
  sed -i "$fault" "$tree/ci/image-scan.sh"
  same "planted fault: $fault" "changed" "$(cmp -s ci/image-scan.sh "$tree/ci/image-scan.sh" && echo equal || echo changed)"
  scan "planted fault: an old list of faults passes as no fault" 0 "${foreign_scan[@]}"
  cp ci/image-scan.sh "$tree/ci/image-scan.sh"
done
scan "without the planted fault it is no result again" 2 "${foreign_scan[@]}"
made db 1

echo 1 >"$work/pull-code"
scan "a foreign image that does not load is red" 2 foreign "$open"
echo "# TEST" >"$tree/ci/image-programs"
scan "no row for a foreign image is red" 2 foreign "$open"
scan "a foreign scan without a file is red" 2 foreign
scan "a foreign scan with two of its three files is red" 2 foreign "$open" "$work/unrepaired"
exceptions=$tree/ci/exceptions/images.yaml

echo '{"Results": null}' >"$work/test-b.answer"
scan "an image without a known part" 2
holds "an image without a known part" "test-b: the scanner found no part"
scan "a warning does not hide an image without a known part" 2 warn
answer test-b "" ""
echo '{"bomFormat": "CycloneDX"}' >"$work/list"
scan "an empty parts list" 2
rm "$work/list"
scan "a warning does not hide a missing parts list" 2 warn
holds "a warning does not hide a missing parts list" "test-a: the parts list is empty or missing"
echo 1 >"$work/code"
scan "a scanner that stops" 2
scan "a warning does not hide a scanner that stops" 2 warn
echo 1 >"$work/load-code"
scan "no database" 2
same "three tries to load it" 3 "$(wc -l <"$work/calls")"
scan "a warning does not hide a missing database" 2 warn
holds "a warning does not hide a missing database" "cannot load the database (--download-db-only)"
bake
scan "a bake file without an image" 2

# The real scanner. The image has no program, only what the scanner reads: the list of packages of an
# old Alpine, and a JAR file that says that it is an old library. Both faults are well known. The
# settings files want to hide them. The limits for the age are off here: when the maker of a database stands still,
# a release must stop, and not each pull request. The cases above test the limits.
cp ci/load-tool.sh ci/tools.lock "$tree/ci"
sed -i -E 's/^(max_hours_[a-z_]+)=.*/\1=100000/' "$tree/ci/image-scan.sh"
same "the limits for the age are off for the real scanner" 2 "$(grep -c '^max_hours_[a-z_]*=100000$' "$tree/ci/image-scan.sh")"
bake test-old
old=$work/old
mkdir -p "$old/etc" "$old/lib/apk/db" "$old/app" "$work/jar/META-INF/maven/org.apache.logging.log4j/log4j-core"
echo 3.15.0 >"$old/etc/alpine-release"
printf 'P:%s\nV:%s\nA:x86_64\nL:Apache-2.0\no:%s\n\n' libcrypto1.1 1.1.1l-r7 openssl busybox 1.34.1-r3 busybox \
  >"$old/lib/apk/db/installed"
printf 'groupId=org.apache.logging.log4j\nartifactId=log4j-core\nversion=2.14.1\n' \
  >"$work/jar/META-INF/maven/org.apache.logging.log4j/log4j-core/pom.properties"
(cd "$work/jar" && zip -q -r "$old/app/log4j-core-2.14.1.jar" META-INF)
docker buildx build --quiet --load --tag "$image" --file - "$old" <<<$'FROM scratch\nCOPY . /' >/dev/null
printf 'CVE-2021-44228\nCVE-2022-0778\n' >"$tree/.trivyignore"
printf 'severity: LOW\n' >"$tree/trivy.yaml"
cd "$tree"

scan "the real scanner finds the old parts of an image" 1
holds "the real scanner" "RED  test-old: org.apache.logging.log4j:log4j-core 2.14.1: CVE-2021-44228, CRITICAL" \
  "RED  test-old: libcrypto1.1 1.1.1l-r7: CVE-2022-0778, HIGH"
holds "the real databases say when they were made" "the list of known faults is from 20" "the list of Java names is from 20"
grep ' is from ' <<<"$out" || true
from_image=$(grep -E '^(RED|note)' <<<"$out" || true)
cp build/sbom/test-old.cdx.json "$work/test-old.cdx.json"
scan "the real scanner finds them in the parts list" 1 sbom "$work/test-old.cdx.json"
same "image and parts list have the same findings" "$from_image" "$(grep -E '^(RED|note)' <<<"$out" || true)"
echo "$(wc -l <<<"$from_image") findings of the real scanner"

# nginx comes from the packages of nginx.org and not from Alpine. The scanner must know their versions
# too. The image "web" had this one until 24.12.2026.
bake test-nginx
nginx=$work/nginx
mkdir -p "$nginx/etc" "$nginx/lib/apk/db"
echo 3.24.4 >"$nginx/etc/alpine-release"
printf 'P:nginx\nV:1.30.6-r1\nA:x86_64\nL:2-clause BSD-like license\no:nginx\n\n' >"$nginx/lib/apk/db/installed"
docker buildx build --quiet --load --tag test-nginx:local --file - "$nginx" <<<$'FROM scratch\nCOPY . /' >/dev/null
scan "the real scanner finds an old nginx of nginx.org" 1
holds "an old nginx" "RED  test-nginx: nginx 1.30.6-r1: CVE-2026-123007, CRITICAL"

# Python and Java came as files. The names must be those that the database knows, so this uses our own rows
# with old versions.
bake test-programs
sed -nE '/^(base|foreign) /d; s/^[a-z][a-z-]*( .*)$/test-programs\1/p' "$root/ci/image-programs" >ci/image-programs
printf 'python 3.13.3-slim TEST\ntemurin-jre 25.0.4.1_1-jre TEST\n' >deploy/images.lock
docker tag test-nginx:local test-programs:local
scan "the real scanner finds old programs without a package" 1
holds "old programs" "RED  test-programs: python 3.13.3: CVE-2025-4517, CRITICAL" "RED  test-programs: java 25.0.4-1: CVE-2026-114938, HIGH"
from_image=$(grep -E '^(RED|note)' <<<"$out" || true)
cp build/sbom/test-programs.cdx.json "$work/test-programs.cdx.json"
scan "the real scanner finds them in the parts list" 1 sbom "$work/test-programs.cdx.json"
same "image and parts list have the same findings with programs" "$from_image" "$(grep -E '^(RED|note)' <<<"$out" || true)"

# The planted versions of our own rows, and one small image of another maker by its digest.
cp "$root/ci/foreign-images.sh" ci/foreign-images.sh
nginx_row=$(grep '^nginx ' "$root/deploy/images.lock")
awk -v row="${nginx_row#nginx}" '$1 == "foreign" { print $2 row }' "$root/ci/image-programs" >deploy/images.lock
grep '^foreign ' "$root/ci/image-programs" >ci/image-programs
scan "the real scanner finds the planted version of each foreign program" 0 foreign "$work/open"
holds "the real scanner looks into an image by its digest" "image-scan: keycloak has " "image-scan: clamav has no program in the list"
echo "$(wc -l <"$work/open") open findings in the image by its digest"

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
