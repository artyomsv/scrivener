#!/usr/bin/env bash
# Copies the standard input to the standard output and replaces each line that has a secret of the stack.
# The log of a public repository is public.
#
#   ci/hide-secrets.sh <secrets folder of the stack> <"$log"
#
# A secret is each line of a file in this folder with 6 characters or more, so also a one-time code.
# Exit code 0: there was no secret. 1: at least one line was replaced. 2: the check could not run, and
# the text is not shown.
set -euo pipefail
export LC_ALL=C # The text can hold any bytes.

fail() {
  echo "hide-secrets: $1" >&2
  exit 2
}

[[ $# -eq 1 && -d $1 ]] || fail "usage: $0 <secrets folder>"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

lines_with_secret() { # file. Prints the numbers of the lines
  { grep -anF -f "$work/secrets" "$1" || [[ $? -eq 1 ]]; } | cut -d: -f1
}

# awk ends the last line of each file, and most of these files have no such end.
find -L "$1" -type f -exec awk 1 {} + | tr -d '\r' | grep -aE '.{6}' | grep -avE '^-----' >"$work/secrets" ||
  fail "there is no secret to search for"
# A search that finds nothing must first find a planted text.
head -n 1 "$work/secrets" | sed 's/.*/TEST&TEST/' >"$work/planted"
[[ $(lines_with_secret "$work/planted") == 1 ]] || fail "the search finds no secret"

cat >"$work/text"
lines_with_secret "$work/text" | sed 's/$/s,.*,(a line with a secret),/' >"$work/change" || fail "cannot search"
sed -f "$work/change" "$work/text"
[[ ! -s $work/change ]]
