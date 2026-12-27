#!/usr/bin/env bash
# Looks into our images before a push, because a public image cannot be called back (part 11, section
# 9.6, rule 2). It reads each layer, also a file that a later layer deletes, the settings with their
# variables, labels and history, the names of the files, and the files inside of JAR, ZIP, tar and gzip.
#
#   ci/push-check.sh                 each image of the bake file as "<name>:local"
#   ci/push-check.sh <name> <image>  one image with the rows of <name>
#
# It finds secrets and private data (the rules of ci/secret-scan.sh), files for secrets, documents,
# pictures, files of testdata/, paths of the home of a person, and each file that ci/push-check.rows does
# not permit. It prints the image, the file and the rule, never what it found.
# Needs Docker, git, tar and Node. Exit code 0: good. 1: a finding. 2: the check is not complete.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
container=""
clean_up() {
  if [[ -n $container ]]; then docker rm --force "$container" >/dev/null 2>&1 || true; fi
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  echo "push-check: $1" >&2
  exit 2
}

load() { # name, image
  mkdir -p "$work/$1/saved"
  docker save "$2" | tar -x -C "$work/$1/saved" || fail "cannot save $2"
  # A second program lists the files of the finished image. It never starts, and can be without a command.
  container=$(docker create --network none "$2" TEST) || fail "cannot look into $2"
  docker export "$container" | tar -t >"$work/$1/files" || fail "cannot list the files of $2"
  docker rm "$container" >/dev/null
  container=""
}

# The end of its log shows if it is complete. A fault here stops nothing at once, also not one of "git add".
# But then the search does not find the planted value, and the report is red.
search() { # folder
  (
    cd "$1"
    git init -q .
    # Git holds these texts only for the search, so it need not compress them.
    git -c core.autocrlf=false -c core.looseCompression=0 add --force .
    "$scan" --staged
  ) >"$1.log" 2>&1 || true
}

case $# in
  0)
    list=$(ci/image-names.sh) || exit 2
    mapfile -t names <<<"$list"
    for name in "${names[@]}"; do load "$name" "$name:local"; done
    ;;
  2)
    names=("$1")
    load "$1" "$2"
    ;;
  *) fail "usage: $0 [<name> <image>]" ;;
esac

node tools/push-check/check.mjs read "$work" "${names[@]}" || fail "the images were not read"
scan=$PWD/ci/secret-scan.sh
export GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null
for folder in "$work"/scan-?; do
  search "$folder" &
done
wait
node tools/push-check/check.mjs report "$work"
