#!/usr/bin/env bash
# Loads a program of ci/tools.lock, compares it with its SHA-256 and prints its path.
# A program with a wrong hash gets no path, so nobody can start it.
#
#   shfmt=$(ci/load-tool.sh shfmt)
set -euo pipefail

table=$(dirname "$0")/tools.lock
store=${DOCVAULT_TOOLS:-${XDG_CACHE_HOME:-$HOME/.cache}/docvault-tools}

fail() {
  echo "load-tool: $1" >&2
  exit 1
}

[[ $# -eq 1 ]] || fail "give the name of one tool"
row=$(awk -v name="$1" '$1 == name { print $2, $3, $4 }' "$table")
read -r sha256 program url <<<"$row"
[[ $sha256 =~ ^[0-9a-f]{64}$ && -n $url ]] || fail "no good row for '$1' in $table"

# The hash is in the name of the folder, so a new version never meets files of the old one.
folder=$store/$1-$sha256
file=$folder/download
mkdir -p "$folder"
if [[ ! -f $file ]]; then
  curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' \
    --retry 2 --retry-delay 5 --retry-all-errors --max-time 300 --output "$file.part" "$url" ||
    fail "cannot load $url"
  mv "$file.part" "$file"
fi
if ! sha256sum --check --status <<<"$sha256  $file"; then
  rm -f "$file"
  fail "wrong SHA-256 of $1 from $url"
fi

if [[ $program == - ]]; then
  chmod +x "$file"
  echo "$file"
  exit
fi
if [[ ! -d $folder/content ]]; then
  rm -rf "$folder/part"
  mkdir "$folder/part"
  if [[ $url == *.zip ]]; then
    unzip -q "$file" -d "$folder/part"
  else
    tar -x -f "$file" -C "$folder/part"
  fi
  mv "$folder/part" "$folder/content"
fi
[[ -f $folder/content/$program ]] || fail "no file $program in the archive of $1"
echo "$folder/content/$program"
