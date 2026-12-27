#!/usr/bin/env bash
# Tests ci/codeql-plan.sh without GitHub: a small program stands for gh. Needs bash, git and jq.
# Then each planted fault in a copy of the script must turn the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$commit".
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
script=${SCRIPT:-$(dirname "$self")/codeql-plan.sh}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
commit=$(printf '1%.0s' {1..64})
other=$(printf '2%.0s' {1..64})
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

mkdir "$work/bin" "$work/tree"
cat >"$work/bin/gh" <<'GH'
#!/usr/bin/env bash
case "$2" in
  repos/TEST/TEST) printf '%s' "$TEST_SETTINGS" ;;
  repos/TEST/TEST/code-scanning/analyses\?*ref=refs/heads/master) printf '%s' "$TEST_ANALYSES" ;;
  *) exit 1 ;;
esac
[[ -n $TEST_ANALYSES ]]
GH
chmod +x "$work/bin/gh"
git init -q "$work/tree"

plan() { # settings, analyses
  local out code=0
  out=$(PATH="$work/bin:$PATH" DOCVAULT_ROOT=$work/tree GITHUB_REPOSITORY=TEST/TEST \
    GITHUB_SHA=$commit GITHUB_REF=refs/heads/master TEST_SETTINGS=$1 TEST_ANALYSES=$2 \
    "$script" 2>/dev/null) || code=$?
  if [[ $code -eq 0 ]]; then echo "$out"; else echo "exit $code"; fi
}
result() { # language, commit, error
  printf '{"category":"/language:%s","commit_sha":"%s","error":"%s"}' "$1" "$2" "$3"
}
add() { # path
  mkdir -p "$(dirname "$work/tree/$1")"
  echo TEST >"$work/tree/$1"
  git -C "$work/tree" add -- "$1"
}

public='{"visibility":"public","fork":false}'
java='languages=["java-kotlin"]'

add design/TEST.js
same "a repository without code is a broken search" "exit 1" "$(plan "$public" '[]')"
add vault-crypto/TEST.java
same "only Java, and no result yet" "$java" "$(plan "$public" '[]')"
same "a private repository" 'languages=[]' "$(plan '{"visibility":"private","fork":false}' '[]')"
same "a fork" 'languages=[]' "$(plan '{"visibility":"public","fork":true}' '[]')"
same "an answer without the visibility" 'languages=[]' "$(plan '{"fork":false}' '[]')"
same "an unchanged master" 'languages=[]' "$(plan "$public" "[$(result java-kotlin "$commit" "")]")"
same "a changed master" "$java" "$(plan "$public" "[$(result java-kotlin "$other" "")]")"
same "a result with an error does not count" "$java" \
  "$(plan "$public" "[$(result java-kotlin "$commit" TEST)]")"
same "GitHub does not answer" "exit 1" "$(plan "$public" "")"
add ui/src/TEST.tsx
add docproc/TEST.py
same "new folders bring their languages" \
  'languages=["java-kotlin","javascript-typescript","python"]' "$(plan "$public" '[]')"
same "only the languages without a result" 'languages=["javascript-typescript","python"]' \
  "$(plan "$public" "[$(result java-kotlin "$commit" "")]")"

plant() { # title of the case that must turn red, sed command
  local copy=$work/fault.sh out code=0
  sed "$2" "$script" >"$copy"
  chmod +x "$copy"
  if cmp -s "$copy" "$script"; then
    same "planted fault: $1" "a changed script" "the sed command changed nothing"
    return
  fi
  out=$(SCRIPT=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

if [[ -z ${SCRIPT:-} ]]; then
  plant "a private repository" 's/\.visibility == "public" and //'
  plant "a fork" 's/ and \.fork == false//'
  plant "a changed master" 's/\.commit_sha == $commit and //'
  plant "a result with an error does not count" 's/ and \.error == ""//'
  plant "a repository without code is a broken search" "s| ':!design/'||"
  plant "new folders bring their languages" "/'\\*.py'/d"
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
