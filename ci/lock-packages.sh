#!/usr/bin/env bash
# Reads all lock files in Git with osv-scanner and prints one JSON array with every library:
#   {file, where, ecosystem, name, version, licences, groups, vulnerabilities}
# "where" is the folder of the lock file, "." for the top level.
#
#   ci/lock-packages.sh advisories   known faults, from osv.dev
#   ci/lock-packages.sh licences     also the licences, from deps.dev
#
# Exit code 2: a lock file was not read or a service did not answer.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "lock-packages: $1" >&2
  exit 2
}

case "$#/${1:-}" in
  1/advisories) options=() ;;
  1/licences) options=(--licenses) ;;
  *) fail "usage: $0 advisories|licences" ;;
esac

# The scanner knows some names only. So each file is given with the name of its format.
format_of() { # path
  case ${1##*/} in
    *gradle.lockfile) echo gradle.lockfile ;;
    package-lock.json) echo package-lock.json ;;
    requirements.lock | requirements.txt) echo requirements.txt ;;
  esac
}

has_entry() { # path
  case ${1##*/} in
    *gradle.lockfile) grep -qE '^[^#=]+:[^#=]+:[^=]+=' "$1" ;;
    package-lock.json) jq --exit-status '.packages | any(keys[]; . != "")' "$1" >/dev/null ;;
    requirements.lock | requirements.txt) grep -qE '^[A-Za-z0-9]' "$1" ;;
  esac
}

osv=$(ci/load-tool.sh osv-scanner) || fail "no osv-scanner"
list=$(git ls-files -- ':(glob)**/*gradle.lockfile' ':(glob)**/package-lock.json' \
  ':(glob)**/requirements.lock' ':(glob)**/requirements.txt')
[[ -n $list ]] || fail "there is no lock file"
files=()
while IFS= read -r file; do
  if has_entry "$file"; then
    files+=("$file")
    options+=("--lockfile=$(format_of "$file"):$file")
  fi
done <<<"$list"
[[ ${#files[@]} -gt 0 ]] || fail "no lock file names a library"

# Without this empty file, an osv-scanner.toml beside a lock file could hide a finding.
: >"$work/no-settings.toml"
code=0
"$osv" scan source --config "$work/no-settings.toml" --no-resolve --all-packages --format json \
  --output-file "$work/answer.json" "${options[@]}" >"$work/log" 2>&1 || code=$?
# 1 means that there are findings. Every other code is a scan that is not complete.
if [[ $code -gt 1 ]]; then
  cat "$work/log" >&2
  fail "osv-scanner ended with exit code $code"
fi

jq --arg root "$PWD" '
  [.results[] | (.source.path | ltrimstr($root) | ltrimstr($root[1:]) | ltrimstr("/")) as $file
    | .packages[] | {
        $file,
        where: (if $file | contains("/") then $file | sub("/[^/]*$"; "") else "." end),
        ecosystem: .package.ecosystem,
        name: .package.name,
        version: .package.version,
        licences: (.licenses // []),
        groups: (.groups // []),
        vulnerabilities: (.vulnerabilities // [])
      }]' "$work/answer.json" >"$work/packages.json" || fail "cannot read the answer of osv-scanner"

# A file that the scanner reads as empty looks like a file without a fault.
for file in "${files[@]}"; do
  jq --exit-status --arg file "$file" 'any(.[]; .file == $file)' "$work/packages.json" >/dev/null ||
    fail "the scanner found no library in $file"
done
cat "$work/packages.json"
