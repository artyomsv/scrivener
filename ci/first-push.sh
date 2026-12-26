#!/usr/bin/env bash
# The first image on ghcr.io (part 11, section 4.12). It has one TEST- file and nothing foreign, so
# it shows if the rights, the link to this repository and a read without a login work.
#
#   ci/first-push.sh build           builds it on this machine, pushes nothing
#   ci/first-push.sh push            builds it, looks into it with ci/push-check.sh, and pushes it. Only in first-push.yml on master, and only
#                                    after the owner has set FIRST_PUSH_PERMITTED to "yes" on GitHub
#   ci/first-push.sh read <digest>   loads it without a login
#
# Expect the image to be public at the moment of the push. It can never become private again, and other
# people can keep a copy. So the word of the owner is the only gate.
set -euo pipefail

image=ghcr.io/artyomsv/docvault/test-push
source=https://github.com/artyomsv/scrivener

fail() {
  echo "first-push: $1" >&2
  exit 1
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
# An own empty folder: no login of this machine is used, and ours is deleted at the end.
export DOCKER_CONFIG=$work/docker
mkdir "$DOCKER_CONFIG" "$work/context"

build() {
  commit=$(git -C "$(dirname "$0")" rev-parse HEAD)
  [[ $commit =~ ^[0-9a-f]{64}$ ]] || fail "the commit ID has not 64 characters"
  tag=$image:sha-${commit:0:12}
  echo "TEST-content" >"$work/context/TEST-file"
  docker build --quiet --tag "$tag" --file - "$work/context" <<EOF
FROM scratch
COPY TEST-file /TEST-file
LABEL org.opencontainers.image.title=test-push
LABEL org.opencontainers.image.revision=$commit
LABEL org.opencontainers.image.licenses="All rights reserved"
LABEL org.opencontainers.image.source=$source
EOF
  echo "first-push: built $tag"
}

case "${1:-}" in
  build)
    [[ $# -eq 1 ]] || fail "'build' takes no more words"
    build
    ;;
  push)
    [[ $# -eq 1 ]] || fail "'push' takes no more words"
    [[ ${FIRST_PUSH_PERMITTED:-} == yes ]] || fail "the owner has not permitted the first public push"
    [[ ${GITHUB_REPOSITORY:-} == artyomsv/scrivener && ${GITHUB_REF:-} == refs/heads/master &&
      ${GITHUB_EVENT_NAME:-} == workflow_dispatch ]] || fail "only a run by hand on master may push"
    [[ -n ${GITHUB_TOKEN:-} ]] || fail "GITHUB_TOKEN is missing"
    build
    "$(dirname "$0")/push-check.sh" test-push "$tag" || fail "the image is not good for everybody to see"
    docker login ghcr.io --username "${GITHUB_ACTOR:-}" --password-stdin <<<"$GITHUB_TOKEN"
    docker push "$tag"
    echo "first-push: pushed $(docker image inspect --format '{{index .RepoDigests 0}}' "$tag")"
    ;;
  read)
    [[ $# -eq 2 && $2 =~ ^sha256:[0-9a-f]{64}$ ]] || fail "give the digest as sha256:<64 characters>"
    docker pull "$image@$2"
    found=$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.source"}}' "$image@$2")
    [[ $found == "$source" ]] || fail "the source label is '$found'"
    echo "first-push: read without a login"
    ;;
  *) fail "usage: $0 build|push|read <digest>" ;;
esac
