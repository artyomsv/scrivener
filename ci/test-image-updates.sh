#!/usr/bin/env bash
# Tests ci/image-updates.sh without the network: a small program stands for curl and plays a registry.
# Then each planted fault in a copy of the script must turn the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$digest".
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
script=${SCRIPT:-$(dirname "$self")/image-updates.sh}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
old=sha256:$(printf '1%.0s' {1..64})
new=sha256:$(printf '2%.0s' {1..64})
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

# The registry answers only with a token, and it gives the list of tags in two pages. Images:
#   test/same     nothing new. Its other tags have another form or another first number
#   test/rebuilt  the tag of its version has a new digest
#   test/newer    1.10 is on the second page and is higher than 1.9
#   test/java     its numbers have the form of Java
mkdir "$work/bin"
cat >"$work/bin/curl" <<'CURL'
#!/usr/bin/env bash
url=${!#}
login=no
while [[ $# -gt 0 ]]; do
  case "$1" in
    --dump-header) head=$2 ;;
    --output) body=$2 ;;
    --header) if [[ $2 == "Authorization: Bearer TEST-token" ]]; then login=yes; fi ;;
  esac
  shift
done
reply() { # status, header, body
  printf 'HTTP/2 %s\r\n%s\r\n\r\n' "$1" "$2" >"$head"
  printf '%s' "$3" >"$body"
  printf '%s' "$1"
  exit 0
}
if [[ $url == "https://auth.invalid/token?service=TEST&scope=repository:test:pull" ]]; then
  reply 200 "TEST: a" '{"token":"TEST-token"}'
elif [[ $login == no ]]; then
  reply 401 'WWW-Authenticate: Bearer realm="https://auth.invalid/token",service="TEST",scope="repository:test:pull"' ""
fi
case "$url" in
  https://registry-1.docker.io/v2/test/same/manifests/1.9 | \
    https://registry-1.docker.io/v2/test/same/manifests/1.9-jre-alpine | \
    https://registry-1.docker.io/v2/test/word/manifests/1.9_base-slim | \
    https://registry-1.docker.io/v2/test/newer/manifests/1.9)
    reply 200 "Docker-Content-Digest: $TEST_OLD" "" ;;
  https://registry-1.docker.io/v2/test/rebuilt/manifests/1.9 | \
    https://registry-1.docker.io/v2/test/newer/manifests/1.10)
    reply 200 "docker-content-digest: $TEST_NEW" "" ;;
  https://registry-1.docker.io/v2/test/java/manifests/1.0.5_8-jre)
    reply 200 "Docker-Content-Digest: $TEST_OLD" "" ;;
  https://registry-1.docker.io/v2/test/java/manifests/1.0.5.1_2-jre)
    reply 200 "Docker-Content-Digest: $TEST_NEW" "" ;;
  https://registry-1.docker.io/v2/test/java/tags/list\?n=1000)
    reply 200 "TEST: a" '{"tags":["1.0.5.1_2-jre","1.0.5_8-jre","1.0.4.1_9-jre","1.0.6_1-jdk","1.0.7-jre","2.0.1_1-jre"]}' ;;
  https://registry-1.docker.io/v2/test/word/manifests/1.10_base-slim)
    reply 200 "Docker-Content-Digest: $TEST_NEW" "" ;;
  https://registry-1.docker.io/v2/test/word/tags/list\?n=1000)
    reply 200 "TEST: a" '{"tags":["1.9_base-slim","1.10_base-slim","1.11_base","1.12","2.0_base-slim"]}' ;;
  https://registry-1.docker.io/v2/test/newer/tags/list\?n=1000)
    reply 200 'Link: </v2/test/newer/tags/list?last=TEST>; rel="next"' '{"tags":["1.8","1.9"]}' ;;
  https://registry-1.docker.io/v2/test/newer/tags/list\?last=TEST)
    reply 200 "TEST: a" '{"tags":["1.10"]}' ;;
  https://registry-1.docker.io/v2/test/*/tags/list\?n=1000)
    reply 200 "TEST: a" '{"tags":["1.8","1.9","1.9.1","1.11-alpine","2.0","latest"]}' ;;
  *) reply 404 "TEST: a" "" ;;
esac
CURL
chmod +x "$work/bin/curl"

updates() { # row... The output and the exit code
  local code=0 before
  printf '%s\n' "# TEST" "" "$@" >"$work/images.lock"
  before=$(sha256sum "$work/images.lock")
  PATH="$work/bin:$PATH" TEST_OLD=$old TEST_NEW=$new "$script" "$work/images.lock" \
    >"$work/log" 2>/dev/null || code=$?
  [[ $(sha256sum "$work/images.lock") == "$before" ]] || echo "the file changed"
  echo "$(cat "$work/log") exit $code"
}

same "nothing new" "ok   TEST-a 1.9 exit 0" "$(updates "TEST-a 1.9 docker.io/test/same@$old")"
same "the same version with a new digest" \
  "NEW  TEST-a 1.9 was built again: docker.io/test/rebuilt@$new exit 0" \
  "$(updates "TEST-a 1.9 docker.io/test/rebuilt@$old")"
same "a newer version on the second page" \
  "NEW  TEST-a 1.10 instead of 1.9: docker.io/test/newer@$new exit 0" \
  "$(updates "TEST-a 1.9 docker.io/test/newer@$old")"
same "a version with two words behind the number" "ok   TEST-a 1.9-jre-alpine exit 0" \
  "$(updates "TEST-a 1.9-jre-alpine docker.io/test/same@$old")"
same "a newer version with a word after the line below" \
  "NEW  TEST-a 1.10_base-slim instead of 1.9_base-slim: docker.io/test/word@$new exit 0" \
  "$(updates "TEST-a 1.9_base-slim docker.io/test/word@$old")"
same "a newer version of Java" \
  "NEW  TEST-a 1.0.5.1_2-jre instead of 1.0.5_8-jre: docker.io/test/java@$new exit 0" \
  "$(updates "TEST-a 1.0.5_8-jre docker.io/test/java@$old")"
same "an unknown image is red and hides no other one" "ok   TEST-b 1.9 exit 1" \
  "$(updates "TEST-a 1.9 docker.io/test/unknown@$old" "TEST-b 1.9 docker.io/test/same@$old")"
same "the node of kind has its digest on another page" \
  "ask  kind-node 1.9: the page of the release of kind in ci/tools.lock has the digest exit 0" \
  "$(updates "kind-node 1.9 docker.io/test/rebuilt@$old")"
same "a version that is old on purpose gets no line" " exit 0" \
  "$(updates "TEST-a-before 1.8 docker.io/test/same@$old")"
same "a row without a digest" " exit 1" "$(updates "TEST-a 1.9 docker.io/test/same")"
same "a file without a row" " exit 1" "$(updates)"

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
  plant "nothing new" 's/^  newest=.*/  newest=$(sort --version-sort "$work\/tags" | tail -n 1)/'
  plant "the same version with a new digest" 's/if \[\[ $digest != "$known" \]\]/if false/'
  plant "a newer version on the second page" 's/ --version-sort//'
  plant "a version with two words behind the number" 's/(-\[a-z0-9.\]+)\*/(-[a-z0-9.]+)?/'
  plant "a newer version with a word after the line below" 's/(_\[a-z0-9\]+)?/(_[0-9]+)?/'
  plant "a newer version of Java" 's/ | tr _ "~"//'
  plant "an unknown image is red and hides no other one" 's/ || red=1$/ || exit 1/'
  plant "the node of kind has its digest on another page" 's/== kind-node/== TEST/'
  plant "a version that is old on purpose gets no line" 's/== \*-before/== TEST/'
  plant "a file without a row" '/-gt 0 ]] || problem/d'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
