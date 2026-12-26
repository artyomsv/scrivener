#!/usr/bin/env bash
# Tests ci/foreign-images.sh with small programs that stand for Docker, curl and sudo. Then each planted
# fault in a copy of the script must turn the named case red. In CI two more cases use the real Docker:
# it loads from the second source, and it refuses a source with another content.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold texts like "$image".
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(cd "$(dirname "$0")/.." && pwd)
script=${SCRIPT:-$root/ci/foreign-images.sh}
work=$(mktemp -d)
settings=/etc/docker/daemon.json
server=""
changed=no
clean_up() {
  if [[ -n $server ]]; then kill "$server" 2>/dev/null || true; fi
  if [[ $changed == yes ]]; then
    if [[ -f $work/settings-before ]]; then sudo cp "$work/settings-before" "$settings"; else sudo rm -f "$settings"; fi
    sudo systemctl reload docker
  fi
  rm -rf "$work"
}
trap clean_up EXIT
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

# shellcheck source=ci/planted-faults.sh
. "$root/ci/planted-faults.sh"

export TEST_ANSWERS=$work/answers
digest=$(printf TEST | sha256sum | cut -d ' ' -f 1)
mkdir -p "$work/ci" "$work/deploy" "$work/bin"
cp "$script" "$work/ci/foreign-images.sh"
chmod +x "$work/ci/foreign-images.sh"
printf '%s\n' "TEST-hub 1 docker.io/library/test-hub@sha256:$digest" "TEST-more 1 docker.io/test/more@sha256:$digest" \
  "TEST-other 1 quay.io/test/other@sha256:$digest" "TEST-tag 1 docker.io/test/tag:1" >"$work/deploy/images.lock"
# "here" holds the images of this machine, "hub" and "quay" are there when that registry answers.
cat >"$work/bin/docker" <<'EOF'
#!/usr/bin/env bash
case "$1 $2" in
  "image inspect") grep -qxF "$3" "$TEST_ANSWERS/here" ;;
  "info --format") cat "$TEST_ANSWERS/daemon" ;;
  "pull --quiet")
    echo "pull ${3%@*}" >>"$TEST_ANSWERS/calls"
    case $3 in
      docker.io/*) [[ -e $TEST_ANSWERS/hub || $(cat "$TEST_ANSWERS/daemon") == *mirror.gcr.io* ]] ;;
      *) [[ -e $TEST_ANSWERS/quay ]] ;;
    esac || exit 1
    echo "$3" | tee -a "$TEST_ANSWERS/here"
    ;;
  *) exit 1 ;;
esac
EOF
cat >"$work/bin/curl" <<'EOF'
#!/usr/bin/env bash
echo "ask ${*: -1}" >>"$TEST_ANSWERS/calls"
[[ -e $TEST_ANSWERS/second ]] || exit 22
while [[ $1 != --output ]]; do shift; done
cp "$TEST_ANSWERS/second" "$2"
EOF
cat >"$work/bin/sudo" <<'EOF'
#!/usr/bin/env bash
if [[ $* != "systemctl reload docker" ]]; then exec "$@"; fi
echo reload >>"$TEST_ANSWERS/calls"
jq --compact-output '."registry-mirrors"' "$DOCVAULT_DOCKER_SETTINGS" >"$TEST_ANSWERS/daemon"
EOF
printf '#!/usr/bin/env bash\n' >"$work/bin/sleep"
chmod +x "$work/bin/"*

reset() { # name of an answer that is there...
  rm -rf "$TEST_ANSWERS"
  mkdir "$TEST_ANSWERS"
  touch "$TEST_ANSWERS/here" "$TEST_ANSWERS/calls"
  echo null >"$TEST_ANSWERS/daemon"
  echo '{ "TEST": 1 }' >"$TEST_ANSWERS/settings"
  local name
  for name in "$@"; do printf TEST >"$TEST_ANSWERS/$name"; done
}
load() { # name... Prints the exit code and the calls
  local code=0
  PATH="$work/bin:$PATH" GITHUB_ACTIONS=${CI_WORD-true} DOCVAULT_DOCKER_SETTINGS=$TEST_ANSWERS/settings \
    "$work/ci/foreign-images.sh" "$@" >"$work/out" 2>&1 || code=$?
  echo "$code $(paste -sd '|' "$TEST_ANSWERS/calls")"
}
says() { if grep -qF "$1" "$work/out"; then echo yes; else cat "$work/out"; fi; }
hub="pull docker.io/library/test-hub"
ask="ask https://mirror.gcr.io/v2/library/test-hub/manifests/sha256:$digest"

test_load() {
  reset hub second
  same "Docker Hub is the first source" "0 $hub" "$(load TEST-hub)"
  same "an image that is here is not loaded again" "0 $hub" "$(load TEST-hub)"
  reset second
  same "after a refusal the second source gives the image" "0 $hub|$ask|reload|$hub" "$(load TEST-hub)"
  same "the other settings of Docker stay" '{"TEST":1,"registry-mirrors":["https://mirror.gcr.io"]}' \
    "$(jq --compact-output . "$TEST_ANSWERS/settings")"
  reset second
  same "two images at the same time change the settings once" "0 1" \
    "$(load TEST-hub TEST-more | cut -d ' ' -f 1) $(grep -c reload "$TEST_ANSWERS/calls")"
  reset
  echo "TEST another content" >"$TEST_ANSWERS/second"
  same "the second source with a wrong digest is refused" "1 $hub|$ask" "$(load TEST-hub)"
  same "it says why" yes "$(says "gives another content for TEST-hub")"
  reset
  same "an image that no source has: three more tries, then red" "1 $hub|$ask|$hub|$hub|$hub" "$(load TEST-hub)"
  same "it says that the second source does not have it" yes "$(says "mirror.gcr.io does not have it")"
  reset quay
  same "a red image beside a good one" 1 "$(load TEST-hub TEST-other | cut -d ' ' -f 1)"
  reset second
  other="pull quay.io/test/other"
  same "another registry has no second source" "1 $other|$other|$other|$other" "$(load TEST-other)"
  reset second
  same "the computer of a person keeps its settings" "1 $hub|$hub|$hub|$hub" "$(CI_WORD="" load TEST-hub)"
  reset hub second
  same "a row without a digest" "1 " "$(load TEST-tag)"
  same "a name without a row" "1 " "$(load TEST-none)"
  same "no name" "1 " "$(load)"
  same "a node of a cluster asks the same two sources in this order" "registry-1.docker.io mirror.gcr.io" \
    "$("$work/ci/foreign-images.sh" --node | sed -n 's/^\[host\."https:\/\/\(.*\)"\]$/\1/p' | paste -sd ' ')"
}

find_fault() { # title of the case that must turn red, sed command
  local copy out code=0
  copy=$(mktemp "$work/planted.XXXX")
  sed "$2" "$script" >"$copy"
  if cmp -s "$copy" "$script"; then
    echo "the sed command changed nothing"
    return
  fi
  out=$(SCRIPT=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then echo found; else echo "not found, exit $code"; fi
}
plant() { fault_later "$1" find_fault "$@"; }

# The real Docker of this machine. A source of our own gives a wrong content for each question.
test_real_docker() {
  local image=docker.io/library/docvault-test-none@sha256:$digest real
  if [[ -f $settings ]]; then cp "$settings" "$work/settings-before"; fi
  changed=yes
  real=$(command -v docker)
  # Only the first load is refused. The rest is the real program.
  printf '#!/usr/bin/env bash\nif [[ $1 == pull && ! -e %q ]]; then touch %q; exit 1; fi\nexec %q "$@"\n' \
    "$work/refused" "$work/refused" "$real" >"$work/bin/docker"
  rm "$work/bin/"{curl,sudo,sleep}
  docker image rm --force "$(awk '$1 == "alpine" { print $3 }' "$root/deploy/images.lock")" >/dev/null 2>&1 || true
  same "the real Docker takes the second source" "0 yes" \
    "$(PATH="$work/bin:$PATH" "$script" alpine >"$work/out" 2>&1 && echo 0 || cat "$work/out") $(says "so mirror.gcr.io is the second source")"
  same "the real Docker knows it" yes "$(docker info --format '{{json .RegistryConfig.Mirrors}}' | grep -q mirror.gcr.io && echo yes)"

  node -e 'require("node:http").createServer((ask, answer) => {
    if (ask.url.includes("/manifests/")) console.log("asked");
    answer.setHeader("Content-Type", "application/vnd.oci.image.manifest.v1+json");
    answer.end(ask.url === "/v2/" ? "{}" : "{\"schemaVersion\":2,\"TEST\":1}");
  }).listen(0, "127.0.0.1", function () { console.log(this.address().port); });' >"$work/server" &
  server=$!
  until [[ -s $work/server ]]; do sleep 0.1; done
  jq --null-input --arg source "http://127.0.0.1:$(head -n 1 "$work/server")" '{"registry-mirrors": [$source]}' |
    sudo tee "$settings" >/dev/null
  sudo systemctl reload docker
  sleep 2
  same "the real Docker refuses a source with a wrong digest" "refused, asked" \
    "$(docker pull --quiet "$image" >/dev/null 2>&1 && echo loaded || echo refused), $(sed -n 2p "$work/server")"
}

test_load
if [[ -z ${SCRIPT:-} ]]; then
  plant "Docker Hub is the first source" '0,/^  if docker pull --quiet "$image"; then return; fi$/s//  :/'
  plant "the second source with a wrong digest is refused" '/^  \[\[ "sha256:/d'
  plant "the other settings of Docker stay" "s/if \[\[ -f \$settings \]\]; then cat \"\$settings\"; else echo '{}'; fi/echo '{}'/"
  plant "two images at the same time change the settings once" '/^  flock 9/d;/^  if knows_second/d'
  plant "the computer of a person keeps its settings" 's/ \&\& ${GITHUB_ACTIONS:-} == true//'
  plant "a row without a digest" 's/@sha256:\[0-9a-f\]{64}\$ \]\]/ ]]/'
  plant "a red image beside a good one" 's/ || red=1/ || true/'
  fault_results
  if [[ ${GITHUB_ACTIONS:-} == true ]]; then test_real_docker; fi
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
