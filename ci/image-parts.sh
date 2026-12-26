#!/usr/bin/env bash
# Looks if the parts list of an image can see each library of Debian in it. "docproc" gets only the files that
# it needs, so a library could come without the entry of its package. Then the scan for known faults and the
# check of the licences are green, because they see nothing. The way of each library: its file, the list of
# the files of its package, the entry of the package, the licence text, and the parts list.
#
#   ci/image-parts.sh                        each image of the bake file with packages of Debian. Reads
#                                            build/sbom/<name>.cdx.json, which ci/image-scan.sh writes
#   ci/image-parts.sh <name> <image> <list>  one image with its parts list
#
# Not here: Python itself and its packages (/usr/local, /opt), because Debian does not know them.
# Exit code 0: the lists see all of them. 1: a library without one of these. 2: the check did not run.
# Needs Docker and jq.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
container=""
# shellcheck disable=SC2329 # The trap below calls it.
clean_up() {
  if [[ -n $container ]]; then docker rm --force "$container" >/dev/null 2>&1 || true; fi
  chmod -R u+rwX "$work" 2>/dev/null || true
  rm -rf "$work"
}
trap clean_up EXIT

# These images must have a list of packages. Without this, an image that loses its list would look like one
# that never had packages of Debian.
debian=" docproc "

fail() {
  echo "image-parts: $1" >&2
  exit 2
}

broken() { # text
  echo "RED  $name: $1"
  red=1
}

# Programs and libraries start with the same four signs. Debian lists some files below a link, so each path
# is the one without links.
find_libraries() {
  local file
  while IFS= read -r file; do
    if [[ $(head -c 4 "$file" | tr -d '\0\177') == ELF ]]; then echo "${file#./}"; fi
  done < <(find . -type f -not -path './usr/local/*' -not -path './opt/*')
}

find_owners() { # writes: path, package
  local list package path
  for list in "$tree"/var/lib/dpkg/info/*.md5sums; do
    package=$(basename "$list" .md5sums)
    while IFS= read -r path; do
      path=${path#*  }
      if [[ -f $tree/$path ]]; then echo "$(realpath --relative-to="$tree" "$tree/$path") ${package%%:*}"; fi
    done <"$list"
  done
}

check_image() { # name, image, parts list
  local list=$3 file package count=0
  name=$1
  tree=$work/$name
  mkdir "$tree"
  container=$(docker create --network none "$2" TEST) || fail "there is no image $2"
  if ! docker cp "$container:/var/lib/dpkg/status" - >/dev/null 2>&1; then
    docker rm "$container" >/dev/null
    container=""
    if [[ $debian == *" $name "* ]]; then
      images=$((images + 1))
      broken "the image has no list of its packages, /var/lib/dpkg/status"
    fi
    return
  fi
  images=$((images + 1))
  docker export "$container" | tar -x -C "$tree" --no-same-owner --exclude='dev/*' || fail "cannot read $2"
  docker rm "$container" >/dev/null
  container=""
  [[ -s $list ]] || fail "$list is missing, start ci/image-scan.sh first"

  jq --raw-output '.components[] | select(.purl // "" | startswith("pkg:deb/")) | .name' "$list" |
    LC_ALL=C sort -u >"$work/listed" || fail "cannot read $list"
  sed -n 's/^Package: //p' "$tree/var/lib/dpkg/status" | LC_ALL=C sort -u >"$work/entries"
  find_owners >"$work/owners"
  (cd "$tree" && find_libraries) >"$work/libraries"
  while IFS= read -r file; do
    count=$((count + 1))
    package=$(awk -v file="$file" '$1 == file { print $2; exit }' "$work/owners")
    if [[ -z $package ]]; then
      broken "/$file is in no list of a package"
    elif ! grep -qxF -- "$package" "$work/entries"; then
      broken "/$file is of $package, which has no entry"
    fi
  done <"$work/libraries"
  [[ $count -gt 0 ]] || fail "$name has no library"
  while IFS= read -r package; do
    if [[ ! -s $tree/usr/share/doc/$package/copyright ]]; then broken "$package has no licence text"; fi
    if ! grep -qxF -- "$package" "$work/listed"; then broken "$package is not in the parts list"; fi
  done <"$work/entries"
  echo "image-parts: $name has $count libraries and programs of $(wc -l <"$work/entries") packages"
}

red=0
images=0
case $# in
  0)
    names=$(ci/image-names.sh) || exit 2
    for one in $names; do check_image "$one" "$one:local" "build/sbom/$one.cdx.json"; done
    ;;
  3) check_image "$@" ;;
  *) fail "usage: $0 [<name> <image> <list>]" ;;
esac
[[ $images -gt 0 ]] || fail "no image has packages of Debian"
exit "$red"
