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

exception() { # name of the image, days from now
  printf -- '- id: TEST-ADVISORY-0000\n  where: "%s"\n  reason: TEST-reason\n  until: %s\n' \
    "$1" "$(date --utc --date "$2 days" +%F)" >"$exceptions"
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
if [[ \$* == *--download-* ]]; then exit "\$(cat "$work/load-code")"; fi
name=\$(grep -oE '[a-z-]+(:local|\.cdx\.json)' <<<"\$*" | tail -n 1)
while [[ \$1 != --output ]]; do shift; done
if [[ \$name == *:local && \$(tail -n 1 "$work/calls") == *cyclonedx* ]]; then
  cp "$work/list" "\$2"
else
  name=\${name%:local}
  cp "$work/\${name%.cdx.json}.answer" "\$2"
fi
exit "\$(cat "$work/code")"
STUB
chmod +x "$tree/ci/load-tool.sh" "$work/trivy"
echo "# TEST" >"$tree/ci/image-programs"
echo 0 >"$work/code"
echo 0 >"$work/load-code"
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
  bake test-a test-b
  scan "$base without an image" 2 warn
  holds "$base without an image" "no image stands on the base '$base'"
done
bake test-a test-b
echo "# TEST" >"$tree/ci/image-programs"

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
# settings files want to hide them.
cp ci/load-tool.sh ci/tools.lock "$tree/ci"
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
sed -nE '/^base /d; s/^[a-z][a-z-]*( .*)$/test-programs\1/p' "$root/ci/image-programs" >ci/image-programs
printf 'python 3.13.3-slim TEST\ntemurin-jre 25.0.4.1_1-jre TEST\n' >deploy/images.lock
docker tag test-nginx:local test-programs:local
scan "the real scanner finds old programs without a package" 1
holds "old programs" "RED  test-programs: python 3.13.3: CVE-2025-4517, CRITICAL" "RED  test-programs: java 25.0.4-1: CVE-2026-114938, HIGH"
from_image=$(grep -E '^(RED|note)' <<<"$out" || true)
cp build/sbom/test-programs.cdx.json "$work/test-programs.cdx.json"
scan "the real scanner finds them in the parts list" 1 sbom "$work/test-programs.cdx.json"
same "image and parts list have the same findings with programs" "$from_image" "$(grep -E '^(RED|note)' <<<"$out" || true)"

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
