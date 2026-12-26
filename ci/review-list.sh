#!/usr/bin/env bash
# Prints as Markdown the changed files that decide about the checks themselves. A pull request brings
# its own checks, so the second reader reads these files first (part 11, section 5).
#
#   ci/review-list.sh pull_request <base> <head>
#   ci/review-list.sh push <before> <after>
#   ci/review-list.sh schedule|workflow_dispatch <any> <commit>   nothing changed, so nothing to read
set -euo pipefail

if [[ $# -ne 3 || ! $1 =~ ^(pull_request|push|schedule|workflow_dispatch)$ ]]; then
  echo "usage: $0 pull_request|push|schedule|workflow_dispatch <commit> <commit>" >&2
  exit 2
fi
head=$(git rev-parse --verify --quiet --end-of-options "$3^{commit}") || {
  echo "review-list: no commit '$3'" >&2
  exit 2
}

printf '### Read first: changed files that decide about the checks\n\n'
if [[ $1 == schedule || $1 == workflow_dispatch ]]; then
  echo "None. This run tests the whole commit and not a change."
  exit
fi
if ! base=$(git rev-parse --verify --quiet --end-of-options "$2^{commit}"); then
  echo "There is no commit to compare with. Read all of .github, ci, arch and quarantine.yaml."
  exit
fi
range="$base..$head"
[[ $1 == push ]] || range="$base...$head"
files=$(git diff --name-only --no-renames "$range" -- \
  ':(top).github' ':(top)ci' ':(top)arch' ':(top,glob)**/quarantine.yaml')
if [[ -z $files ]]; then
  echo "None."
else
  # A name of a file is foreign text. Without its own "`" it cannot leave the code format.
  # shellcheck disable=SC2016 # Nothing here is a command.
  sed -e 's/`/?/g' -e 's/.*/- `&`/' <<<"$files"
fi
