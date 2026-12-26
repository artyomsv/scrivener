#!/usr/bin/env bash
# Tests ci/first-push.sh. A small program stands before Docker: it only writes down "login", "push"
# and "pull", so this test never talks to ghcr.io. The build and the look into the image are real. Needs Docker and Node.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
tag=ghcr.io/artyomsv/docvault/test-push:sha-$(git rev-parse HEAD | cut -c 1-12)
clean_up() {
  docker image rm --force "$tag" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT
digest=sha256:$(printf '0%.0s' {1..64})
real=$(command -v docker)
mkdir "$work/bin"
cat >"$work/bin/docker" <<EOF
#!/usr/bin/env bash
echo "\$*" >>"$work/calls"
case "\$*" in
  login*) cat >"$work/token" ;;
  push* | pull*) ;;
  image*RepoDigests*) echo "TEST@$digest" ;;
  image*@sha256*) cat "$work/label" ;;
  build*) shift && exec "$real" build \${TEST_LABEL:+--label "\$TEST_LABEL"} "\$@" ;;
  *) exec "$real" "\$@" ;;
esac
EOF
chmod +x "$work/bin/docker"
echo https://github.com/artyomsv/scrivener >"$work/label"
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

run() { # title, exit code, text of the output, calls that leave this machine, NAME=value..., word...
  local title=$1 wanted=$2 text=$3 calls=$4 code=0 out
  shift 4
  : >"$work/calls"
  out=$(env -u FIRST_PUSH_PERMITTED -u GITHUB_TOKEN PATH="$work/bin:$PATH" "$@" 2>&1) || code=$?
  same "$title" "exit $wanted" "exit $code"
  same "$title: names it" yes "$(grep -qF -- "$text" <<<"$out" && echo yes || echo "$out")"
  same "$title: calls" "$calls" "$(grep -oE '^(login|push|pull)' "$work/calls" | paste -sd ' ' || true)"
}

good=(FIRST_PUSH_PERMITTED=yes GITHUB_REPOSITORY=artyomsv/scrivener GITHUB_REF=refs/heads/master
  GITHUB_EVENT_NAME=workflow_dispatch GITHUB_ACTOR=TEST-actor GITHUB_TOKEN=TEST-token)
script=ci/first-push.sh

run "a build pushes nothing" 0 "built $tag" "" "$script" build
same "the image has one file" TEST-file "$(
  id=$(docker create "$tag" TEST)
  docker export "$id" | tar -t | grep -vE '/$|^(\.dockerenv|dev/|etc/)'
  docker rm "$id" >/dev/null
)"
same "the label links the repository" https://github.com/artyomsv/scrivener \
  "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.source"}}' "$tag")"

run "a permitted push" 0 "pushed TEST@$digest" "login push" "${good[@]}" "$script" push
same "the token comes only through the input" "TEST-token 0" "$(cat "$work/token") $(grep -c TEST-token "$work/calls" || true)"
run "an image with a secret" 1 'secret-name in "(labels) test.password"' "" "${good[@]}" TEST_LABEL=test.password=TEST "$script" push
run "without the word of the owner" 1 "the owner has not permitted" "" "${good[@]}" FIRST_PUSH_PERMITTED= "$script" push
run "another word of the owner" 1 "the owner has not permitted" "" "${good[@]}" FIRST_PUSH_PERMITTED=no "$script" push
run "another branch" 1 "only a run by hand on master" "" "${good[@]}" GITHUB_REF=refs/heads/TEST "$script" push
run "a pull request" 1 "only a run by hand on master" "" "${good[@]}" GITHUB_EVENT_NAME=pull_request "$script" push
run "a fork" 1 "only a run by hand on master" "" "${good[@]}" GITHUB_REPOSITORY=TEST/scrivener "$script" push
run "no token" 1 "GITHUB_TOKEN is missing" "" "${good[@]}" GITHUB_TOKEN= "$script" push

run "a read" 0 "read without a login" pull "$script" read "$digest"
run "a read by a tag" 1 "give the digest" "" "$script" read latest
echo TEST >"$work/label"
run "a foreign image" 1 "the source label is 'TEST'" pull "$script" read "$digest"
run "no word" 1 "usage:" "" "$script"

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
