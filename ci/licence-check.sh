#!/usr/bin/env bash
# Compares the licence of each library in the lock files with ci/licences/permitted (part 09,
# section 6). Then it writes one text for each library that is in an image: the licence and the
# notices that the library ships. The images take this folder as a part of /licenses.
#
#   ci/licence-check.sh [folder for the texts, build/licences if it is not given]
#
# The licences come from deps.dev. A licence that it cannot name is a row in ci/licences/known.
# An exception is an entry in ci/exceptions/licences.yaml.
# Exit code 0: every licence is permitted. 1: a finding. 2: the check did not run.
set -euo pipefail
cd "$(dirname "$0")/.."

texts=${1:-build/licences}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "licence-check: $1" >&2
  exit 2
}

# One line "<registry> <name> <version>" for each library that is in an image. The modules below run
# only on our machines, so their libraries are tools.
shipped() {
  local file
  while IFS= read -r file; do
    case $file in
      arch/* | build-logic/* | fake-ai/* | stack-tests/*) ;;
      */*) sed -nE 's/^([^#:=]+:[^:=]+):([^=]+)=(.*,)?runtimeClasspath(,.*)?$/Maven \1 \2/p' "$file" ;;
    esac
  done < <(git ls-files -- ':(glob)**/gradle.lockfile')
  if [[ -f ui/package-lock.json ]]; then
    jq --raw-output '.packages | to_entries[] | select(.key != "" and (.value.dev | not))
      | "npm \(.value.name // (.key | sub(".*node_modules/"; ""))) \(.value.version)"' ui/package-lock.json
  fi
  if [[ -f docproc/requirements.lock ]]; then
    sed -nE 's/^([A-Za-z0-9._-]+)(\[[^]]*\])?==([^ ;\\]+).*/PyPI \1 \3/p' docproc/requirements.lock
  fi
}

rows() { # file, names of the columns as JSON
  sed -E '/^ *(#|$)/d' "$1" | jq --raw-input --argjson columns "$2" \
    '[splits(" +")] as $row | if ($row | length) != ($columns | length) then error("a bad row: \(.)") else . end
      | [$columns, $row] | transpose | map({(.[0]): .[1]}) | add' | jq --slurp .
}

ci/lock-packages.sh licences >"$work/packages.json" || exit 2
permitted=$(rows ci/licences/permitted '["place", "licence"]') || fail "cannot read ci/licences/permitted"
known=$(rows ci/licences/known '["registry", "library", "licence", "address"]') || fail "cannot read ci/licences/known"
shipped=$(shipped | sort -u | jq --raw-input . | jq --slurp .) || fail "cannot read a lock file"
jq --argjson permitted "$permitted" --argjson known "$known" --argjson shipped "$shipped" \
  --from-file ci/licence-check.jq "$work/packages.json" >"$work/result.json" || fail "cannot compare the licences"

red=0
unused=$(jq --raw-output '.unused[] | "RED  ci/licences/known: no library needs the row \(.)"' "$work/result.json")
if [[ -n $unused ]]; then
  echo "$unused"
  red=1
fi
jq '[.libraries[] | select(.permitted | not)
  | .where[] as $where | {ids: ["\(.registry) \(.name)"], $where,
    text: "\(.registry) \(.name) \(.version) \(if .shipped then "in an image" else "in a tool" end): \(.read)"}]' \
  "$work/result.json" >"$work/findings.json"
code=0
ci/check-exceptions.sh ci/exceptions/licences.yaml "$work/findings.json" || code=$?
[[ $code -le 1 ]] || exit 2
[[ $code -eq 0 ]] || red=1

jq --raw-output '.libraries | group_by(.read)[] | "     \(length) x \(.[0].read)"' "$work/result.json"
jq --raw-output '.libraries[] | select(.shipped) | [.registry, .name, .version, .licence] | @tsv' \
  "$work/result.json" >"$work/shipped.tsv"
ci/licence-texts.sh "$work/shipped.tsv" "$texts" || {
  code=$?
  [[ $code -eq 1 ]] || exit 2
  red=1
}
jq --raw-output '"licence-check: \(.libraries | length) libraries, \([.libraries[] | select(.shipped)] | length) of them in an image"' \
  "$work/result.json"
exit "$red"
