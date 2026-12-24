#!/usr/bin/env bash
# Writes one file for each library of a list, with the licence and the notices that it ships. Each
# library is loaded from its registry and compared with the hash in our own files.
#
#   ci/licence-texts.sh <list> <folder>
#
# A line of the list: registry, name, version, licence, with tabs. A library without a text of its
# own needs ci/licences/texts/<registry>~<name>.txt. For Apache-2.0 the general text is enough: it is
# the same for everybody. Python libraries need no copy: their texts are in the installed folder.
# Exit code 0: each library has a text. 1: one has none. 2: a file cannot be loaded or has a wrong hash.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
own=ci/licences/texts
central=https://repo1.maven.org/maven2
mirror=https://maven-central.storage-download.googleapis.com/maven2
licence_name='(^|/)(un)?(licen[cs]e|copying)[^/]*$'
notice_name='(^|/)notice[^/]*$'
no_text='\.(class|java|js|cjs|mjs|ts|json|map|properties|html?)$'

fail() {
  echo "licence-texts: $1" >&2
  exit 2
}

[[ $# -eq 2 ]] || fail "usage: $0 <list> <folder>"
list=$1
folder=$2

# One line "<name> <version> <jar> <SHA-256>" for each jar that Gradle may load. A library with only
# a POM, for example a list of versions, has "-" and no hash.
java_files() {
  awk -F '"' '
    function end() { if (library != "" && !jars) print library "\t-\t-" }
    /<component / { end(); library = $2 ":" $4 "\t" $6; jars = 0 }
    /<artifact / { file = $2 }
    /<sha256 / && file ~ /\.jar$/ { print library "\t" file "\t" $2; jars++; file = "" }
    END { end() }
  ' gradle/verification-metadata.xml
}

# One line "<name> <version> <address> <SHA-512 in base64>".
npm_files() {
  [[ ! -f ui/package-lock.json ]] || jq --raw-output '.packages | to_entries[] | select(.key != "")
    | [.value.name // (.key | sub(".*node_modules/"; "")), .value.version, .value.resolved // "-",
        (.value.integrity // "-" | sub("^sha512-"; ""))] | @tsv' ui/package-lock.json
}

# Writes "$work/plan": registry, name, version, licence, address, hash, file.
make_plan() {
  local registry name version licence rows file hash path number=0
  java_files >"$work/java"
  npm_files >"$work/npm"
  : >"$work/plan"
  while IFS=$'\t' read -r registry name version licence; do
    case $registry in
      Maven) rows=$(awk -F '\t' -v n="$name" -v v="$version" '$1 == n && $2 == v { print $3 "\t" $4 }' "$work/java") ;;
      npm) rows=$(awk -F '\t' -v n="$name" -v v="$version" '$1 == n && $2 == v { print $3 "\t" $4; exit }' "$work/npm") ;;
      PyPI) continue ;;
      *) fail "unknown registry '$registry'" ;;
    esac
    [[ -n $rows ]] || fail "no hash of $registry $name $version in our files"
    while IFS=$'\t' read -r file hash; do
      number=$((number + 1))
      if [[ $registry == Maven && $file != - ]]; then
        path=${name%%:*}
        file=$central/${path//.//}/${name#*:}/$version/$file
      fi
      printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
        "$registry" "$name" "$version" "${licence:--}" "$file" "$hash" "$work/files/$number" >>"$work/plan"
    done <<<"$rows"
  done <"$list"
}

# Loads the files that are still missing. Maven Central answers 429 when many machines behind one
# address ask it, so each second try asks its mirror. The hash decides if a file is good, not the server.
load_missing() { # server for the Java libraries
  local address file
  while IFS=$'\t' read -r _ _ _ _ address _ file; do
    [[ $address != - && ! -f $file ]] || continue
    printf 'url = "%s"\noutput = "%s"\n' "${address/#"$central"/"$1"}" "$file"
  done <"$work/plan" >"$work/curl"
  [[ -s $work/curl ]] || return 0
  curl --config "$work/curl" --parallel --parallel-max 5 --fail --remove-on-error --silent \
    --show-error --location --proto '=https' --proto-redir '=https' --max-time 120 2>"$work/errors"
}

load_all() {
  local pause
  mkdir "$work/files"
  for pause in 5 20 0; do
    if load_missing "$central" || load_missing "$mirror"; then return; fi
    echo "licence-texts: $(wc -l <"$work/errors" | tr -d ' ') errors, the last one: $(tail -n 1 "$work/errors")" >&2
    sleep "$pause"
  done
  fail "cannot load each library"
}

good_hash() { # registry, hash, file
  case $1 in
    Maven) sha256sum --check --status <<<"$2  $3" ;;
    npm) [[ $(openssl dgst -sha512 -binary "$3" | base64 --wrap 0) == "$2" ]] ;;
  esac
}

# Prints the texts of one library file. In an npm package only those of the top folder count.
texts_of() { # registry, file, pattern of the names
  local names name
  if [[ $1 == Maven ]]; then names=$(unzip -Z1 "$2"); else names=$(tar -tzf "$2" | grep -E '^[^/]+/[^/]+$' || true); fi
  names=$(grep -iE "$3" <<<"$names" | grep -viE "$no_text" || true)
  while IFS= read -r name; do
    [[ -n $name ]] || continue
    printf '\n--- %s\n\n' "${name#package/}"
    if [[ $1 == Maven ]]; then unzip -p "$2" "$name"; else tar -xzOf "$2" "$name"; fi
  done <<<"$names"
}

# The text of a library that ships none.
text_without_file() { # registry, name, licence
  local file=$1~$2
  file=$own/${file//[:\/]/\~}.txt
  if [[ ! -f $file ]]; then
    [[ $3 == Apache-2.0 ]] || return 1
    file=$own/Apache-2.0.txt
  fi
  printf '\n--- %s\n\n' "$3"
  cat "$file"
}

missing=0
write_texts() {
  local registry name version licence address hash file target text
  while IFS=$'\t' read -r registry name version licence address hash file; do
    # A list of versions holds no code, so no image holds it.
    [[ $address != - ]] || continue
    good_hash "$registry" "$hash" "$file" || fail "wrong hash of $registry $name $version from $address"
    target=$registry~$name~$version
    target=$folder/${target//[:\/]/\~}.txt
    text=$(texts_of "$registry" "$file" "$licence_name")
    if [[ -z $text ]] && ! text=$(text_without_file "$registry" "$name" "$licence"); then
      echo "RED  $registry $name $version ships no licence text, add one to $own/"
      missing=$((missing + 1))
      continue
    fi
    # A library can have more than one file, for example one for each processor.
    [[ -s $target ]] || printf '%s %s %s\nLicence: %s\nSource: %s\n' \
      "$registry" "$name" "$version" "$licence" "$address" >"$target"
    printf '%s\n%s\n' "$text" "$(texts_of "$registry" "$file" "$notice_name")" >>"$target"
  done <"$work/plan"
}

make_plan
load_all
mkdir -p "$folder"
rm -f "$folder"/*.txt
write_texts
echo "licence-texts: $(find "$folder" -type f | wc -l | tr -d ' ') texts in $folder"
[[ $missing -eq 0 ]]
