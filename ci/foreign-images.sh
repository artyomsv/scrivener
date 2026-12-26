#!/usr/bin/env bash
# Loads foreign images before something starts them (part 11, section 3, rule 8). Docker Hub gives only
# some images in a time to a machine without a login, and many jobs of GitHub have one address together.
# So in CI there is a second source, a public copy of Docker Hub at Google. This file is the only place
# for this rule.
#
#   ci/foreign-images.sh <name in deploy/images.lock>...
#   ci/foreign-images.sh --node      prints the same rule for the nodes of a test cluster (containerd)
#
# Docker Hub comes first. Only after a refusal the script asks the second source, and compares the SHA-256
# of its answer with the digest of deploy/images.lock. Then it names the source in the settings of Docker
# of this machine. The name of the image stays the same, and Docker compares each part with the digest
# too. Nothing here needs a login. An image that the second source does not have, or that is not from
# Docker Hub, gets three tries at its own registry. Then the job is red.
# On the computer of a person the settings of Docker never change.
# Exit code 0: all images are here. 1: one is not.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
list=$here/../deploy/images.lock
second=mirror.gcr.io
settings=${DOCVAULT_DOCKER_SETTINGS:-/etc/docker/daemon.json} # Only the test sets the name
kinds=application/vnd.oci.image.index.v1+json,application/vnd.docker.distribution.manifest.list.v2+json
kinds+=,application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json

say() { echo "foreign-images: $1"; }

if [[ "$*" == --node ]]; then
  echo 'server = "https://registry-1.docker.io"'
  for host in registry-1.docker.io "$second"; do
    printf '[host."https://%s"]\n  capabilities = ["pull", "resolve"]\n' "$host"
  done
  exit
fi
[[ $# -gt 0 ]] || {
  echo "foreign-images: give one or more names of deploy/images.lock" >&2
  exit 1
}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

second_has() { # name, image. 0: the same content. 1: it does not have it. 2: another content
  local path=${2#docker.io/} answer=$work/$1.answer
  curl --fail --silent --show-error --proto '=https' --max-time 60 --header "Accept: $kinds" \
    --output "$answer" "https://$second/v2/${path%@*}/manifests/${path#*@}" || return 1
  [[ "sha256:$(sha256sum <"$answer" | cut -d ' ' -f 1)" == "${path#*@}" ]] || return 2
}

knows_second() { docker info --format '{{json .RegistryConfig.Mirrors}}' | grep -qF "https://$second"; }

use_second() { # Changes the settings of Docker, only once for all images. The containers go on
  exec 9>"$work/lock"
  flock 9 || return 1
  if knows_second; then return; fi
  if [[ -f $settings ]]; then cat "$settings"; else echo '{}'; fi |
    jq --arg source "https://$second" '."registry-mirrors" = [$source]' >"$work/settings" || return 1
  sudo tee "$settings" <"$work/settings" >/dev/null || return 1
  sudo systemctl reload docker || return 1
  local try
  for try in {1..20}; do
    if knows_second; then return; fi
    sleep 0.5
  done
  say "Docker did not take the second source after $try looks"
  return 1
}

load() { # name
  local image code=0 pause
  image=$(awk -v name="$1" '$1 == name { print $3 }' "$list")
  if [[ ! $image =~ @sha256:[0-9a-f]{64}$ ]]; then
    say "deploy/images.lock has no good row '$1'"
    return 1
  fi
  if docker image inspect "$image" >/dev/null 2>&1; then return; fi
  if docker pull --quiet "$image"; then return; fi
  if [[ $image == docker.io/* && ${GITHUB_ACTIONS:-} == true ]]; then
    second_has "$1" "$image" || code=$?
    case $code in
      0)
        say "Docker Hub refuses $1, so $second is the second source"
        use_second || return 1
        ;;
      1) say "Docker Hub refuses $1, and $second does not have it" ;;
      *)
        say "$second gives another content for $1 than deploy/images.lock names. Nothing is loaded"
        return 1
        ;;
    esac
  fi
  for pause in 5 15; do
    if docker pull --quiet "$image"; then return; fi
    sleep "$pause"
  done
  docker pull --quiet "$image" || {
    say "cannot load $image"
    return 1
  }
}

running=()
for name in "$@"; do
  load "$name" &
  running+=($!)
done
red=0
for one in "${running[@]}"; do wait "$one" || red=1; done
exit "$red"
