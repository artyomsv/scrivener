#!/usr/bin/env bash
# Tests ci/dependency-scan.sh and ci/lock-packages.sh in a small repository. A small program stands
# for osv-scanner and gives planted answers. The last case asks the real scanner and osv.dev.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"
cd "$(dirname "$0")/.."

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

scan() { # title, exit code, texts that the output must hold...
  local title=$1 wanted=$2 code=0 out text
  shift 2
  git -C "$tree" add --all --force
  out=$("$tree/ci/dependency-scan.sh" 2>&1) || code=$?
  same "$title" "exit $wanted" "exit $code"
  for text in "$@"; do
    if grep -qF -- "$text" <<<"$out"; then
      same "$title: names it" "$text" "$text"
    else
      same "$title: names it" "$text" "$out"
    fi
  done
}

lock() { # path, library with version
  mkdir -p "$(dirname "$tree/$1")"
  printf '# TEST\n%s=runtimeClasspath\nempty=TEST\n' "$2" >"$tree/$1"
}

# The answer for one lock file.
answer() { # lock file, highest score, word of the severity, fixed version, ID
  jq --null-input --arg path "$tree/$1" --arg score "$2" --arg word "$3" --arg fixed "$4" \
    --arg id "${5:-TEST-ADVISORY-0000}" '
    {results: [{source: {path: $path, type: "lockfile"}, packages: [{
      package: {name: "test:a", version: "0.0.1", ecosystem: "Maven"},
      groups: [{ids: [$id], aliases: [$id, "TEST-OTHER-NAME"], max_severity: $score}],
      vulnerabilities: [{$id, database_specific: {severity: $word}, affected: [
        {package: {name: "test:a", ecosystem: "Maven"}, ranges: [{type: "ECOSYSTEM",
          events: ([{introduced: "0"}] + (if $fixed == "" then [] else [{$fixed}] end))}]},
        {package: {name: "test:other", ecosystem: "Maven"},
          ranges: [{type: "ECOSYSTEM", events: [{introduced: "0"}, {fixed: "9.9.9"}]}]}]}]
    }]}]}' >"$work/answer.json"
}

clean() { # lock file
  jq --null-input --arg path "$tree/$1" '{results: [{source: {path: $path},
    packages: [{package: {name: "test:a", version: "0.0.1", ecosystem: "Maven"}}]}]}' >"$work/answer.json"
}

exception() { # where, days from now
  printf -- '- id: TEST-ADVISORY-0000\n  where: "%s"\n  reason: TEST-reason\n  until: %s\n' \
    "$1" "$(date --utc --date "$2 days" +%F)" >"$tree/ci/exceptions/dependencies.yaml"
}

mkdir -p "$tree/ci/exceptions"
cp ci/{dependency-scan.sh,dependency-scan.jq,lock-packages.sh,check-exceptions.sh} "$tree/ci"
git init -q -b TEST "$tree"
cat >"$tree/ci/load-tool.sh" <<STUB
#!/usr/bin/env bash
if [[ \$1 == osv-scanner ]]; then echo "$work/osv-scanner"; else "$root/ci/load-tool.sh" "\$1"; fi
STUB
cat >"$work/osv-scanner" <<STUB
#!/usr/bin/env bash
printf '%s\n' "\$@" >"$work/arguments"
while [[ \$# -gt 0 ]]; do
  if [[ \$1 == --output-file ]]; then cp "$work/answer.json" "\$2"; fi
  shift
done
exit "\$(cat "$work/code")"
STUB
chmod +x "$tree/ci/load-tool.sh" "$work/osv-scanner"
echo "[]" >"$tree/ci/exceptions/dependencies.yaml"
echo 1 >"$work/code"
file=TEST-a/gradle.lockfile

scan "no lock file" 2 "there is no lock file"
lock "$file" test:a:0.0.1
clean "$file"
scan "a library without a fault" 0 "dependency-scan: 1 libraries in 1 lock files, 0 blocking findings"
same "the scanner reads the lock file in its format" 1 \
  "$(grep -cxF -- "--lockfile=gradle.lockfile:$file" "$work/arguments")"

answer "$file" 7.0 HIGH 0.0.2
scan "HIGH with a fixed version" 1 "RED  TEST-a: test:a 0.0.1: TEST-ADVISORY-0000, TEST-OTHER-NAME" "fixed in 0.0.2"
exception TEST-a 90
scan "the same with an exception" 0 "Exception until"
exception TEST-a -1
scan "the same with an exception past its date" 1 "ended on"
exception TEST-a 91
scan "the same with an exception that is too long" 1 "more than 90 days"
clean "$file"
exception TEST-a 90
scan "an exception without a finding" 1 "the scan does not find this"
echo "[]" >"$tree/ci/exceptions/dependencies.yaml"

answer "$file" 6.9 MODERATE 0.0.2
scan "below HIGH" 0 "note TEST-a: test:a 0.0.1" "below HIGH"
answer "$file" "" CRITICAL 0.0.2
scan "CRITICAL without a number" 1 "RED  TEST-a: test:a 0.0.1"
answer "$file" 9.8 "" 0.0.2
scan "9.8 without a word" 1 "RED  TEST-a: test:a 0.0.1"
answer "$file" 9.8 CRITICAL ""
scan "CRITICAL, and only another library has a fixed version" 0 "note TEST-a:" "no fixed version"
answer "$file" 9.8 CRITICAL 0.0.2
jq '.results[0].packages[0] |= (.package = {name: "TEST_a.b", version: "0.0.1", ecosystem: "PyPI"}
  | .vulnerabilities[0].affected[0].package.name = "test-a-b")' "$work/answer.json" >"$work/python.json"
mv "$work/python.json" "$work/answer.json"
scan "a Python library with another form of its name" 1 "RED  TEST-a: TEST_a.b 0.0.1" "fixed in 0.0.2"
answer "$file" "" "" "" MAL-TEST-0000
scan "malware without a number and without a fixed version" 1 "RED  TEST-a:" "malware"

lock gradle.lockfile test:a:0.0.1
answer gradle.lockfile 7.0 HIGH 0.0.2
scan "a lock file that the scanner read as empty" 2 "the scanner found no library in $file"
rm "${tree:?}/${file:?}"
scan "a lock file at the top level" 1 "RED  .: test:a 0.0.1"
echo 127 >"$work/code"
scan "a scan that is not complete" 2 "ended with exit code 127"

# The real scanner. These versions are old and have well-known faults. The settings file wants to
# hide one of them.
cp ci/load-tool.sh ci/tools.lock "$tree/ci"
lock gradle.lockfile org.apache.logging.log4j:log4j-core:2.14.1
lock settings-gradle.lockfile org.apache.logging.log4j:log4j-core:2.14.1
mkdir -p "$tree/docproc" "$tree/tools" "$tree/ui"
echo 'jinja2==2.4.1' >"$tree/docproc/requirements.lock"
echo 'jinja2==2.4.1' >"$tree/tools/requirements.txt"
cat >"$tree/ui/package-lock.json" <<'JSON'
{"name": "test", "version": "0.0.0", "lockfileVersion": 3, "packages": {"": {"name": "test", "version": "0.0.0"},
  "node_modules/minimist": {"version": "0.0.8", "resolved": "https://registry.npmjs.org/minimist/-/minimist-0.0.8.tgz"}}}
JSON
printf '[[IgnoredVulns]]\nid = "GHSA-jfh8-c2jp-5v3q"\n' >"$tree/osv-scanner.toml"
scan "the real scanner finds an old library in each kind of lock file" 1 \
  "RED  .: org.apache.logging.log4j:log4j-core 2.14.1" "GHSA-jfh8-c2jp-5v3q" \
  "RED  docproc: jinja2 2.4.1" "RED  tools: jinja2 2.4.1" "RED  ui: minimist 0.0.8" "5 libraries in 5 lock files"

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
