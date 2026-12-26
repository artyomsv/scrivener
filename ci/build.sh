#!/usr/bin/env bash
# Builds our images (part 11, section 9.1): first all outputs of Java and of the UI, once and on this
# machine, then the images, which only copy them. It pushes nothing. Needs the JDK and the Node of
# ci/tools.lock, jq and the network; for the images also Docker with buildx.
#
#   ci/build.sh                      outputs, then all images
#   ci/build.sh outputs              only the outputs
#   ci/build.sh images [bake word]...  only the images, for example "images web"
#
# With the variable CI it first deletes the paths of ci/no-image-input. Without it, it deletes nothing.
# Exit code 1: something is wrong or did not build.
set -euo pipefail
cd "$(dirname "$0")/.."

java_outputs=(:vault-service:quarkusBuild :gateway:installDist)

fail() {
  echo "build: $1" >&2
  exit 1
}

check_tools() {
  local wanted found
  wanted=$(sed -nE 's|^jdk [0-9a-f]+ jdk-([^/]+)/.*|\1|p' ci/tools.lock)
  found=$("${JAVA_HOME:+$JAVA_HOME/bin/}java" -XshowSettings:properties -version 2>&1 |
    sed -nE 's/^ *java\.runtime\.version = ([0-9.+]+).*/\1/p') || true
  [[ -n $wanted && $found == "$wanted" ]] ||
    fail "Java is '${found:-missing}', but ci/tools.lock has '$wanted'. Set JAVA_HOME to this JDK"
  wanted=$(sed -nE 's|^node [0-9a-f]+ node-(v[0-9.]+)-.*|\1|p' ci/tools.lock)
  found=$(node --version 2>/dev/null) || true
  [[ -n $wanted && $found == "$wanted" ]] ||
    fail "Node is '${found:-missing}', but ci/tools.lock has '$wanted'. Put this Node first in PATH"
}

delete_other_paths() {
  local changed pattern count=0
  [[ -n ${CI:-} ]] || return 0
  changed=$(git status --porcelain --untracked-files=all) || fail "this is no Git repository"
  # A second run finds the paths that the first one deleted. A deleted file holds no lost work.
  changed=$(grep -v '^ D ' <<<"$changed" || true)
  if [[ -n $changed ]]; then
    echo "$changed" >&2
    fail "CI is set, but these files are not committed. Nothing was deleted"
  fi
  while read -r pattern; do
    [[ -n $pattern && $pattern != \#* ]] || continue
    [[ $pattern =~ ^(\*\.)?[A-Za-z0-9][A-Za-z0-9._-]*/?$ ]] || fail "a bad row in ci/no-image-input: $pattern"
    # shellcheck disable=SC2086 # "*.md" stands for files.
    rm -rf -- $pattern
    count=$((count + 1))
  done <ci/no-image-input
  [[ $count -gt 0 ]] || fail "ci/no-image-input has no row"
  echo "build: deleted the $count paths of ci/no-image-input"
}

# One hash over the names and the content of an output and of all files that it comes from.
state() { # folder of the output, input...
  local output=$1 file
  shift
  {
    git ls-files -z --cached --others --exclude-standard -- "$@"
    if [[ -d $output ]]; then find "$output" -type f -print0; fi
  } | while IFS= read -r -d '' file; do
    if [[ -f $file ]]; then printf '%s\0' "$file"; fi
  done | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum
}

# Gradle knows itself what did not change. For the others this remembers it.
once() { # name, folder of the output, command, input...
  local name=$1 output=$2 command=$3 file=build/state/$1
  shift 3
  if [[ -f $file && $(state "$output" "$@") == "$(<"$file")" ]]; then
    echo "build: $name: nothing changed"
    return
  fi
  rm -f "$file"
  "$command"
  state "$output" "$@" >"$file"
}

# No install script of a package runs. ci/npm-install-scripts.allowed has no row for ui.
# shellcheck disable=SC2329 # The function once calls it.
build_ui() {
  (
    cd ui
    npm ci --ignore-scripts --no-audit --no-fund
    npm run build
  )
}

# shellcheck disable=SC2329 # The function once calls it.
collect_licences() { ci/licence-check.sh build/licences; }

build_outputs() {
  local ui red=""
  mkdir -p build/state
  once ui ui/dist build_ui ui ci/tools.lock ci/build.sh >build/ui.log 2>&1 &
  ui=$!
  ./gradlew "${java_outputs[@]}" --console=plain || red+=" Java"
  wait "$ui" || red+=" UI"
  cat build/ui.log
  [[ -z $red ]] || fail "red:$red"
  once licences build/licences collect_licences ':(glob)**/gradle.lockfile' ui/package-lock.json \
    docproc/requirements.txt gradle/verification-metadata.xml ci/licences ci/exceptions ':(glob)ci/licence-*'
}

foreign_image() { # name in deploy/images.lock
  local image
  image=$(awk -v name="$1" '$1 == name { print $3 }' deploy/images.lock)
  [[ $image == *@sha256:* ]] || fail "deploy/images.lock has no row '$1'"
  echo "$image"
}

build_images() { # word for bake...
  COMMIT=$(git rev-parse HEAD)
  [[ $COMMIT =~ ^[0-9a-f]{64}$ ]] || fail "the commit ID has not 64 characters"
  FOREIGN_JRE=$(foreign_image temurin-jre)
  FOREIGN_NGINX=$(foreign_image nginx)
  FOREIGN_ALPINE=$(foreign_image alpine)
  FOREIGN_PYTHON=$(foreign_image python)
  # COPY keeps the rights, and the umask of this machine must not decide who can read a file in the
  # image. The option --chmod of COPY takes the right to open them from the folders below.
  chmod -R u=rwX,go=rX LICENSE NOTICE ci/licences/texts deploy/images/java.options build/licences deploy/keycloak \
    deploy/ops deploy/postgres docproc/docproc docproc/requirements.txt \
    job-contract/src/main/resources/contract ui/dist vault-service/build/quarkus-app web
  # An image has no record of its build: its digest would hold the time.
  BUILDX_NO_DEFAULT_ATTESTATIONS=1
  export COMMIT FOREIGN_JRE FOREIGN_NGINX FOREIGN_ALPINE FOREIGN_PYTHON BUILDX_NO_DEFAULT_ATTESTATIONS
  ci/foreign-images.sh temurin-jre nginx alpine python || fail "a foreign image is not here"
  docker buildx bake --file deploy/images/docker-bake.hcl --progress plain "$@"
}

case "${1:-all}" in
  all | outputs)
    [[ $# -le 1 ]] || fail "'$1' takes no more words"
    check_tools
    delete_other_paths
    build_outputs
    if [[ ${1:-all} == all ]]; then build_images; fi
    ;;
  images)
    shift
    build_images "$@"
    ;;
  *) fail "usage: $0 [outputs|images [bake word]...]" ;;
esac
