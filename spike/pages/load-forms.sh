#!/usr/bin/env bash
# Loads the blank official forms and checks each hash. Use: load-forms.sh <folder>
set -euo pipefail
out=${1:?folder is missing}
list=${FORMS_LIST:-$(dirname "$0")/official-forms.txt}
mkdir -p "$out"
count=0
while read -r hash _ name address; do
  [[ $hash == \#* || -z $hash ]] && continue
  curl --fail --silent --show-error --proto =https --max-time 60 --max-filesize 5000000 -o "$out/$name.part" "$address"
  echo "$hash  $out/$name.part" | sha256sum --check --quiet
  mv "$out/$name.part" "$out/$name"
  count=$((count + 1))
done < "$list"
((count > 0)) || { echo "the list is empty" >&2; exit 1; }
echo "$count forms loaded, each hash is right"
