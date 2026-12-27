#!/usr/bin/env bash
# Asks the registries for newer foreign images than those of deploy/images.lock and prints them with
# their digest. It changes no file: a person decides, changes the row and opens a pull request.
#
#   ci/image-updates.sh [file]
#
# It finds a version that was built again, and the newest version with the same first number. A new
# first number (PostgreSQL 19) needs a plan, so the script does not propose it.
# Exit code 0: each registry answered, also when there is news. 1: a row could not be checked.
set -euo pipefail

file=${1:-$(dirname "$0")/../deploy/images.lock}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
media=application/vnd.oci.image.index.v1+json,application/vnd.docker.distribution.manifest.list.v2+json
media+=,application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json
token=""

problem() { # text
  echo "RED  $1" >&2
  return 1
}

# Prints the status. The answer is in $work/head and $work/body.
send() { # address, curl option...
  local url=$1
  shift
  curl --silent --show-error --location --proto '=https' --proto-redir '=https' \
    --retry 2 --retry-delay 5 --max-time 60 --header "Accept: $media" \
    --dump-header "$work/head" --output "$work/body" --write-out '%{http_code}' "$@" "$url"
}

header() { # name. With redirects the last answer counts
  tr -d '\r' <"$work/head" | awk -v name="$1:" 'tolower($1) == name { $1 = ""; print substr($0, 2) }' |
    tail -n 1
}

# A public image also needs a token. The first answer of the registry says where to get it.
log_in() {
  local challenge realm service scope
  challenge=$(header www-authenticate)
  realm=$(sed -nE 's/.*realm="([^"]+)".*/\1/p' <<<"$challenge")
  service=$(sed -nE 's/.*service="([^"]+)".*/\1/p' <<<"$challenge")
  scope=$(sed -nE 's/.*scope="([^"]+)".*/\1/p' <<<"$challenge")
  [[ $(send "$realm?service=$service&scope=$scope") == 200 ]] || return 1
  token=$(jq --raw-output '.token // .access_token // empty' "$work/body")
  [[ -n $token ]]
}

ask() { # address, curl option...
  local status
  status=$(send "$@" --header "Authorization: Bearer $token") || return 1
  if [[ $status == 401 ]]; then
    log_in || return 1
    status=$(send "$@" --header "Authorization: Bearer $token") || return 1
  fi
  [[ $status == 200 ]]
}

digest_of() { # address of the repository, tag. Sets "digest"
  ask "$1/manifests/$2" --head || return 1
  digest=$(header docker-content-digest)
  [[ $digest =~ ^sha256:[0-9a-f]{64}$ ]]
}

# Sets "newest": the highest tag of the same form and first number. 18.7 never becomes 18.8-alpine.
newest_of() { # address of the repository, version
  local next="$1/tags/list?n=1000" number dots pattern
  number=${2%%[!0-9.]*}
  dots=${number//[!.]/}
  pattern="^${number%%.*}(\\.[0-9]+){${#dots}}${2#"$number"}\$"
  if [[ $2 =~ ^[0-9.]+_[0-9]+(.*)$ ]]; then
    # Java counts 25.0.5_8, 25.0.5.1_2, 25.0.6_9: a number more is possible, and "_" is before ".".
    pattern="^${number%%.*}(\\.[0-9]+)+_[0-9]+${BASH_REMATCH[1]}\$"
  fi
  echo "$2" >"$work/tags"
  while [[ -n $next ]]; do
    ask "$next" || return 1
    jq --raw-output '.tags[]' "$work/body" >>"$work/tags" || return 1
    next=$(header link | sed -nE 's/^<([^>]+)>.*rel="?next"?.*/\1/p')
    # The address of the next page can be without the host.
    if [[ $next == /* ]]; then next=${1%%/v2/*}$next; fi
  done
  newest=$(grep -E "$pattern" "$work/tags" | tr _ "~" | sort --version-sort | tail -n 1 | tr "~" _)
}

check() { # name, version, image with digest
  local name=$1 version=$2 image=$3 host base digest newest news=""
  [[ $version =~ ^[0-9]+(\.[0-9]+)+(_[a-z0-9]+)?(-[a-z0-9.]+)*$ && $image =~ ^([a-z0-9.-]+)/([a-z0-9._/-]+)@(sha256:[0-9a-f]{64})$ ]] ||
    problem "no good row for '$name'" || return 1
  host=${BASH_REMATCH[1]}
  image=$host/${BASH_REMATCH[2]}
  local known=${BASH_REMATCH[3]}
  if [[ $host == docker.io ]]; then host=registry-1.docker.io; fi
  base=https://$host/v2/${image#*/}
  token=""

  digest_of "$base" "$version" || problem "$name: no digest of $version from $host" || return 1
  if [[ $digest != "$known" ]]; then
    news=yes
    echo "NEW  $name $version was built again: $image@$digest"
  fi
  newest_of "$base" "$version" || problem "$name: no list of versions from $host" || return 1
  if [[ $newest != "$version" ]]; then
    digest_of "$base" "$newest" || problem "$name: no digest of $newest from $host" || return 1
    news=yes
    echo "NEW  $name $newest instead of $version: $image@$digest"
  fi
  if [[ -z $news ]]; then echo "ok   $name $version"; fi
}

rows=0
red=0
while read -r name version image; do
  [[ -n $name && $name != \#* ]] || continue
  rows=$((rows + 1))
  if [[ $name == kind-node ]]; then
    echo "ask  $name $version: the page of the release of kind in ci/tools.lock has the digest"
    continue
  fi
  # A version that is old on purpose, for a test of an update.
  if [[ $name == *-before ]]; then continue; fi
  check "$name" "$version" "$image" || red=1
done <"$file"
[[ $rows -gt 0 ]] || problem "no image in $file" || exit 1
exit "$red"
