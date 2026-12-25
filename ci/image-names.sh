#!/usr/bin/env bash
# Prints the names of our images, one per line: the targets of the bake file without the bases.
# An argument is the bake file of another commit.
set -euo pipefail

file=${1:-$(dirname "$0")/../deploy/images/docker-bake.hcl}
names=$(sed -nE 's/^target "([a-z][a-z0-9-]*)".*/\1/p' "$file" | grep -vE '^base-|-base$') || {
  echo "image-names: there is no image in $file" >&2
  exit 1
}
echo "$names"
