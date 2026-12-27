#!/usr/bin/env bash
# Tests ci/licence-check.sh and ci/licence-texts.sh in a small repository. Small programs stand for
# the reader of the lock files and for curl, so the answers and the libraries are planted.
# shellcheck disable=SC2016 # The small programs hold the names of their own variables.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"
cd "$(dirname "$0")/.."
ci/load-tool.sh yq >/dev/null # Later the planted curl loads nothing

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
root=$PWD
tree=$work/tree
cases=0
red=0

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

run() { # title, exit code, texts that the output must hold...
  local title=$1 wanted=$2 code=0 out text
  shift 2
  git -C "$tree" add --all --force
  out=$(PATH="$work/bin:$PATH" "$tree/ci/licence-check.sh" "$work/texts" 2>&1) || code=$?
  same "$title" "exit $wanted" "exit $code"
  for text in "$@"; do
    if grep -qF -- "$text" <<<"$out"; then
      same "$title: names it" "$text" "$text"
    else
      same "$title: names it" "$text" "$out"
    fi
  done
}

# Each argument is one library: "<folder> <registry> <name> <licences as JSON>".
libraries() {
  local where registry name licences
  for library in "$@"; do
    read -r where registry name licences <<<"$library"
    jq --null-input --arg where "$where" --arg ecosystem "$registry" --arg name "$name" --argjson licences "$licences" \
      '{file: "\($where)/TEST", $where, $ecosystem, $name, version: "0.0.1", $licences}'
  done | jq --slurp . >"$work/packages.json"
}

# A row for Maven, which nobody needs when the library below is not there.
known() {
  printf '# TEST\nMaven  test:known*  %s  https://test.invalid/\n' "$1" >"$tree/ci/licences/known"
}

mkdir -p "$tree/ci/exceptions" "$tree/ci/licences/texts" "$tree/gradle" "$tree/TEST-a" "$tree/arch" "$tree/ui" \
  "$work/bin" "$work/files/META-INF" "$work/files/package"
cp ci/{licence-check.sh,licence-check.jq,licence-texts.sh,check-exceptions.sh} "$tree/ci"
git init -q -b TEST "$tree"
printf '#!/usr/bin/env bash\ncat "%s"\n' "$work/packages.json" >"$tree/ci/lock-packages.sh"
printf '#!/usr/bin/env bash\n"%s/ci/load-tool.sh" "$1"\n' "$root" >"$tree/ci/load-tool.sh"
# Copies the planted library of each address to the place that curl would write. A server whose name is
# in the file "busy" gives nothing, but the other files of the same call still arrive.
cat >"$work/bin/curl" <<STUB
#!/usr/bin/env bash
sed -n 's/^url = "\(.*\)"/\1/p' "\$2" | paste - <(sed -n 's/^output = "\(.*\)"/\1/p' "\$2") |
  {
    code=0
    while IFS=\$'\t' read -r url output; do
      server=\${url#https://}
      if grep -qxF "\${server%%/*}" "$work/busy"; then
        echo "TEST-busy" >&2
        code=22
      else
        cp "$work/files/\${url##*/}" "\$output" || code=22
      fi
    done
    exit "\$code"
  }
STUB
: >"$work/busy"
printf '#!/usr/bin/env bash\n' >"$work/bin/sleep"
chmod +x "$tree/ci/lock-packages.sh" "$tree/ci/load-tool.sh" "$work/bin/curl" "$work/bin/sleep"

echo "TEST-licence of the library" >"$work/files/META-INF/LICENSE.txt"
echo "TEST-notice of the library" >"$work/files/META-INF/NOTICE"
echo "TEST-general text" >"$tree/ci/licences/texts/Apache-2.0.txt"
(
  cd "$work/files"
  zip -q a-0.0.1.jar META-INF/LICENSE.txt META-INF/NOTICE
  zip -q b-0.0.1.jar META-INF/NOTICE
  cp META-INF/LICENSE.txt package/LICENSE
  tar -czf c-0.0.1.tgz package/LICENSE
)
hash_of() { sha256sum "$work/files/$1" | cut -d ' ' -f 1; }
component() { # library, hash
  printf '<component group="test" name="%s" version="0.0.1">\n<artifact name="%s-0.0.1.%s">\n<sha256 value="%s"/>\n</artifact>\n</component>\n' \
    "$1" "$1" "$3" "$2"
}
metadata() { # hash of the library a
  {
    component a "$1" jar
    component b "$(hash_of b-0.0.1.jar)" jar
    component bom "$(printf '0%.0s' {1..64})" pom
  } >"$tree/gradle/verification-metadata.xml"
}
metadata "$(hash_of a-0.0.1.jar)"
jq --null-input --arg hash "sha512-$(openssl dgst -sha512 -binary "$work/files/c-0.0.1.tgz" | base64 --wrap 0)" '
  {packages: {"": {version: "0.0.0"},
    "node_modules/@test/c": {version: "0.0.1", resolved: "https://test.invalid/c-0.0.1.tgz", integrity: $hash},
    "node_modules/tool": {version: "0.0.1", dev: true}}}' >"$tree/ui/package-lock.json"
printf 'test:%s:0.0.1=compileClasspath,runtimeClasspath,testRuntimeClasspath\n' a b bom >"$tree/TEST-a/gradle.lockfile"
printf 'test:tool:0.0.1=testRuntimeClasspath\n' >>"$tree/TEST-a/gradle.lockfile"
printf 'test:tool:0.0.1=runtimeClasspath\n' >"$tree/arch/gradle.lockfile"
printf '# TEST\nimage  Apache-2.0\nimage  MIT\nbuild  TEST-tool-licence\n' >"$tree/ci/licences/permitted"
echo "# TEST" >"$tree/ci/licences/known"
echo "[]" >"$tree/ci/exceptions/licences.yaml"

a='TEST-a Maven test:a ["MIT"]'
b='TEST-a Maven test:b ["Apache-2.0"]'
bom='TEST-a Maven test:bom ["Apache-2.0"]'
c='ui npm @test/c ["MIT"]'

libraries "$a" "$b" "$bom" "$c" 'TEST-a Maven test:tool ["TEST-tool-licence"]' 'ui npm tool ["TEST-tool-licence"]'
run "good licences" 0 "licence-check: 6 libraries, 4 of them in an image" "3 texts in"
same "one text for each library with code" "Maven~test~a~0.0.1.txt Maven~test~b~0.0.1.txt npm~@test~c~0.0.1.txt" \
  "$(cd "$work/texts" && echo *)"
same "the texts that a library ships" "TEST-licence of the library TEST-notice of the library" \
  "$(grep '^TEST-' "$work/texts/Maven~test~a~0.0.1.txt" | paste -s -d ' ')"
same "a library with only a notice gets the general text" "TEST-general text TEST-notice of the library" \
  "$(grep '^TEST-' "$work/texts/Maven~test~b~0.0.1.txt" | paste -s -d ' ')"
same "the text of an npm library" "TEST-licence of the library" "$(grep '^TEST-' "$work/texts/npm~@test~c~0.0.1.txt")"

echo repo1.maven.org >"$work/busy"
run "Maven Central is busy, its mirror is not" 0 "3 texts in"
echo maven-central.storage-download.googleapis.com >>"$work/busy"
run "no server gives the library" 2 "the last one: TEST-busy" "cannot load each library"
: >"$work/busy"

libraries "$a" 'TEST-a Maven test:b ["TEST-licence"]'
run "a licence outside the list" 1 "RED  TEST-a: Maven test:b 0.0.1 in an image: TEST-licence"
libraries "$a" 'TEST-a Maven test:b ["TEST-tool-licence"]'
run "a licence for tools in an image" 1 "RED  TEST-a: Maven test:b 0.0.1 in an image"
for unknown in '[]' '["non-standard"]' '["UNKNOWN"]'; do
  libraries "$a" "TEST-a Maven test:b $unknown"
  run "no known licence: $unknown" 1 "RED  TEST-a: Maven test:b 0.0.1"
  libraries "$a" "ui npm tool $unknown"
  run "no known licence of an npm library: $unknown" 1 "RED  ui: npm tool 0.0.1 in a tool"
done

libraries 'TEST-a Maven test:a ["TEST-licence","MIT"]'
run "a POM with two licences lets us choose" 0
libraries 'ui npm tool ["TEST-licence","MIT"]'
run "in npm each licence counts" 1 "RED  ui: npm tool"
for good in "MIT OR TEST-licence" "(TEST-licence OR MIT)" "MIT AND Apache-2.0" "(TEST-licence AND MIT) OR (MIT AND Apache-2.0)"; do
  libraries "ui npm tool [\"$good\"]"
  run "permitted: $good" 0
done
for bad in "MIT AND TEST-licence" "(MIT OR Apache-2.0) AND TEST-licence" "TEST-licence" "MIT WITH TEST-exception" "<yes>"; do
  libraries "ui npm tool [\"$bad\"]"
  run "refused: $bad" 1 "RED  ui: npm tool"
done

libraries 'TEST-a Maven test:known-tool ["non-standard"]'
known MIT
run "a person read the licence" 0
known TEST-licence
run "a person read a licence that is not on the list" 1 "RED  TEST-a: Maven test:known-tool 0.0.1 in a tool: TEST-licence"
known MIT
libraries 'TEST-a Maven test:known-tool ["TEST-licence"]'
run "a row does not hide a licence that the registry names" 1 "RED  TEST-a: Maven test:known-tool" "no library needs the row"
libraries "$a"
run "a row that no library needs" 1 "RED  ci/licences/known: no library needs the row Maven test:known*"
echo "Maven test:known MIT" >"$tree/ci/licences/known"
run "a row without an address" 2 "cannot read ci/licences/known"
echo "# TEST" >"$tree/ci/licences/known"

libraries 'ui npm tool ["TEST-licence"]'
printf -- '- id: npm tool\n  where: ui\n  reason: TEST-reason\n  until: %s\n' "$(date --utc +%F)" >"$tree/ci/exceptions/licences.yaml"
run "a licence with an exception" 0 "Exception until"
libraries 'ui npm tool ["MIT"]'
run "an exception that nothing needs" 1 "the scan does not find this"
echo "[]" >"$tree/ci/exceptions/licences.yaml"

libraries 'TEST-a Maven test:b ["MIT"]'
run "a library without a text. The text of MIT names its authors, so there is no general one" 1 \
  "RED  Maven test:b 0.0.1 ships no licence text"
echo "TEST-own text" >"$tree/ci/licences/texts/Maven~test~b.txt"
run "a text that a person added" 0 "1 texts in"
libraries "$a"
metadata "$(printf '0%.0s' {1..64})"
run "a library with another hash" 2 "wrong hash of Maven test:a 0.0.1"
: >"$tree/gradle/verification-metadata.xml"
run "a library without a hash" 2 "no hash of Maven test:a 0.0.1"

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
