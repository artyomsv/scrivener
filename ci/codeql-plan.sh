#!/usr/bin/env bash
# Prints for codeql.yml which languages CodeQL must look at (part 11, section 4.8):
#
#   languages=["java-kotlin"]
#
# The list is empty in a private repository or a fork, and when each language already has a result
# for this commit. So a night without a change on master does no work, and a night that failed is
# repeated. Needs GH_TOKEN and the right security-events: read.
set -euo pipefail
cd "${DOCVAULT_ROOT:-$(dirname "$0")/..}"

repository=${GITHUB_REPOSITORY:?}
commit=${GITHUB_SHA:?}
ref=${GITHUB_REF:?}

answer() { # reason, language...
  local reason=$1
  shift
  echo "codeql-plan: $reason" >&2
  jq --null-input --compact-output --raw-output '"languages=\($ARGS.positional)"' --args "$@"
}

settings=$(gh api "repos/$repository")
if ! jq --exit-status '.visibility == "public" and .fork == false' <<<"$settings" >/dev/null; then
  answer "the repository is not public, or it is a fork"
  exit
fi

# design/ holds only pictures and mock-ups. Nobody runs its code.
present() { # pattern...
  [[ -n $(git ls-files -- "$@" ':!design/') ]]
}
languages=()
if present '*.java'; then languages+=(java-kotlin); fi
if present '*.ts' '*.tsx' '*.mts' '*.js' '*.mjs'; then languages+=(javascript-typescript); fi
if present '*.py'; then languages+=(python); fi
[[ ${#languages[@]} -gt 0 ]] || {
  echo "codeql-plan: no code found, so the search is broken" >&2
  exit 1
}

analyses=$(gh api "repos/$repository/code-scanning/analyses?tool_name=CodeQL&per_page=100&ref=$ref")
finished=$(
  jq --raw-output --arg commit "$commit" \
    '.[] | select(.commit_sha == $commit and .error == "") | .category' <<<"$analyses"
)
open=()
for language in "${languages[@]}"; do
  grep -qxF "/language:$language" <<<"$finished" || open+=("$language")
done
answer "${#open[@]} of ${#languages[@]} languages have no result for $commit" "${open[@]}"
