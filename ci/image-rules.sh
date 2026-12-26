#!/usr/bin/env bash
# Checks the rules of our images (part 09, sections 5.2 and 7), one function per rule. It looks at
# the image from outside, because some images have no shell. Needs Docker and jq.
#
#   ci/image-rules.sh                 each image of the bake file as "<name>:local"
#   ci/image-rules.sh <name> <image>  one image with the rules of <name>
#
# Exit code 0: each rule is kept. 1: a rule is broken. 2: an image could not be checked.
# Not read: the files inside a JAR file. ci/secret-scan.sh reads what they are made of.
# shellcheck disable=SC2329 # check_image calls each rule by its name.
set -euo pipefail
cd "$(dirname "$0")/.."

# The number of the user (part 09, section 7.1), then the rules that not every image has.
declare -A images=(
  ["web"]="101"
  ["vault-service"]="10010 options"
  ["sandbox-runner"]="10011 options"
  ["gateway"]="10002 options no_shell"
  ["agent"]="10001 options no_shell"
  ["docproc"]="10001 no_shell no_package_manager no_network_tools"
  ["ops-tools"]="10012"
)

# The whole file java.options (part 09, section 7.3), so any other option is refused. The memory
# value can be different in each image.
java_options='-Djava.io.tmpdir=/tmp
-XX:+DisableAttachMechanism
-XX:+ExitOnOutOfMemoryError
-XX:-CreateCoredumpOnCrash
-XX:-HeapDumpOnOutOfMemoryError
-XX:-UsePerfData
-XX:ErrorFile=/tmp/java_error.log
-XX:MaxRAMPercentage=<number>'

shells='(ba|da|a|z|k|mk|c|tc|fi|ya)?sh|busybox|toybox'
package_managers='apk|apt|apt-(get|cache|config|key|mark)|aptitude|dpkg|dpkg-[a-z-]+|pip[0-9.]*|easy_install'
network_tools='curl|wget|wget2|git|nc|ncat|netcat|nc\.(openbsd|traditional)|socat|ssh|scp|sftp|ftp|telnet|rsync|busybox|toybox'
compilers='([a-z0-9_]+-linux-(gnu|musl)-)?(gcc|g\+\+|cc|c\+\+|cpp|clang|clang\+\+|tcc)(-[0-9.]+)?'
secret_files='(.*/)?(\.env(\..+)?|\.netrc|\.pgpass|\.npmrc|\.git-credentials|\.dockercfg|\.docker/config\.json|id_(rsa|dsa|ecdsa|ed25519)|[^/]+\.(key|p12|pfx|jks|keystore)|secrets/.+)'

work=$(mktemp -d)
container=""
clean_up() {
  if [[ -n $container ]]; then docker rm --force "$container" >/dev/null 2>&1 || true; fi
  # A folder of an image can be closed also for its owner.
  chmod -R u+rwX "$work" 2>/dev/null || true
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  echo "image-rules: $1" >&2
  exit 2
}

broken() { # text
  echo "RED  $name: $rule: $1"
  red=1
}

# Reads lines and reports each one.
each_broken() { # text before the line
  local line
  while IFS= read -r line; do
    if [[ -n $line ]]; then broken "$1$line"; fi
  done
}

setting() { # jq filter
  jq --raw-output ".[0].Config | $1" "$folder/image.json"
}

# The files and links of the finished image with their full path, without the folders.
files_named() { # extended regular expression for the whole name
  grep -E "(^|/)($1)\$" "$folder/files" | sed 's|^|/|' || true
}

rule_user() {
  local user
  user=$(setting '.User // ""')
  # Without a group, Docker takes the one of /etc/passwd in the image.
  [[ $user =~ ^$wanted_user(:[1-9][0-9]*)?$ ]] || broken "it is '$user' and not $wanted_user"
}

rule_labels() {
  local commit
  commit=$(git rev-parse HEAD)
  setting '.Labels // {}' | jq --raw-output --arg title "$name" --arg commit "$commit" '
    {"org.opencontainers.image.title": $title, "org.opencontainers.image.revision": $commit,
      "org.opencontainers.image.licenses": "All rights reserved",
      "org.opencontainers.image.source": "https://github.com/artyomsv/scrivener"} as $wanted
    | . as $found
    | ($wanted | to_entries[] | select($found[.key] != .value)
        | "\(.key) is \($found[.key] | tojson) and not \(.value | tojson)"),
      ($found | keys[] | select(in($wanted) | not) | "\(.) is not permitted")' >"$folder/labels"
  each_broken "" <"$folder/labels"
}

rule_licences() {
  local file
  for file in LICENSE NOTICE; do
    grep -qxF "licenses/$file" "$folder/files" || broken "there is no /licenses/$file"
  done
}

# A program that runs with the rights of its owner, and a file that each process can change. Only files: "/tmp"
# is a folder that all can write.
rule_rights() {
  awk '$1 ~ /^[-h]/ && ($1 ~ /^...[sS]/ || $1 ~ /^......[sS]/ || $1 ~ /^........w/) {
    rights = $1
    sub(/^([^ ]+ +){5}/, "")
    print "/" $0 " has the rights " rights
  }' "$folder/rights" >"$folder/open"
  each_broken "" <"$folder/open"
}

# Also looks at the layers below, because a file that a later layer deletes is still in the image.
rule_secrets() {
  local layer count=0
  setting '.Env // [] | .[]' |
    { grep -iE '^[^=]*(password|passwd|secret|token|credential|api_?key|private_?key)[^=]*=.' || true; } |
    { grep -viE '^[^=]*_file=' || true; } | cut -d = -f 1 >"$folder/variables"
  each_broken "a value in the variable " <"$folder/variables"

  mkdir "$folder/saved"
  docker save "$image" | tar -x -C "$folder/saved" || fail "cannot save $image"
  jq --raw-output '.[0].Layers[]' "$folder/saved/manifest.json" >"$folder/layers" || fail "$image has no list of layers"
  while IFS= read -r layer; do
    count=$((count + 1))
    mkdir "$folder/layer"
    # No device of an image can be made here, and none is needed.
    tar -x -f "$folder/saved/$layer" -C "$folder/layer" --no-same-owner --exclude='dev/*' ||
      fail "cannot read layer $count of $image"
    chmod -R u+rwX "$folder/layer"
    (cd "$folder/layer" && find . -type f | sed 's|^\./||') >"$folder/in-layer"
    { grep -xiE "$secret_files" "$folder/in-layer" || true; } >"$folder/named"
    each_broken "layer $count has a file for secrets, /" <"$folder/named"
    # Code 1 is "no key". A file that grep cannot read must not look like that.
    (cd "$folder/layer" && { grep -rlI -e '-----BEGIN [A-Z0-9 ]*PRIVATE KEY' . || [[ $? -eq 1 ]]; }) |
      sed 's|^\./||' >"$folder/keys"
    each_broken "layer $count has a private key in /" <"$folder/keys"
    rm -rf "$folder/layer"
  done <"$folder/layers"
  [[ $count -gt 0 ]] || fail "$image has no layer"
}

rule_no_shell() { each_broken "there is " < <(files_named "$shells"); }

rule_no_package_manager() { each_broken "there is " < <(files_named "$package_managers"); }

rule_no_network_tools() { each_broken "there is " < <(files_named "$network_tools|$compilers"); }

rule_options() {
  local start code=0
  start=$(setting '.Entrypoint // [] | join(" ")')
  [[ $start =~ ^java\ @/app/java\.options\ -jar\ /app/[a-z-]+\.jar$ ]] ||
    broken "the image starts with '$start' and not with 'java @/app/java.options -jar'"
  setting '.Env // [] | .[]' | { grep -E '^(JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS)=' || true; } |
    cut -d = -f 1 >"$folder/variables"
  each_broken "options can come from the variable " <"$folder/variables"

  if ! docker cp "$container:/app/java.options" "$folder/java.options" >/dev/null 2>&1 ||
    [[ ! -f $folder/java.options || -L $folder/java.options ]]; then
    broken "there is no file /app/java.options"
    return
  fi
  sed -E 's/^(-XX:MaxRAMPercentage=)[1-9][0-9]$/\1<number>/' "$folder/java.options" | LC_ALL=C sort >"$folder/found"
  LC_ALL=C sort <<<"$java_options" >"$folder/wanted"
  LC_ALL=C comm -13 "$folder/found" "$folder/wanted" >"$folder/missing"
  LC_ALL=C comm -23 "$folder/found" "$folder/wanted" >"$folder/other"
  each_broken "the file does not have " <"$folder/missing"
  each_broken "the file must not have " <"$folder/other"

  if [[ -s $folder/missing || -s $folder/other ]]; then return; fi

  # A new Java can drop an option. It stops at a name that it does not know, and for an old name it
  # only prints a warning.
  docker run --rm --network none --read-only --tmpfs /tmp --entrypoint java "$image" \
    @/app/java.options -version >"$folder/start" 2>&1 || code=$?
  if [[ $code -ne 0 ]]; then
    broken "Java does not start: $(head -n 1 "$folder/start")"
  elif grep -qi warning "$folder/start"; then
    broken "Java warns: $(grep -i -m 1 warning "$folder/start")"
  fi
}

check_image() { # name, image
  local words rule
  name=$1
  image=$2
  folder=$work/$name
  read -r -a words <<<"${images[$name]:-}"
  [[ ${#words[@]} -gt 0 ]] || fail "there are no rules for '$name'"
  wanted_user=${words[0]}
  mkdir "$folder"
  docker image inspect "$image" >"$folder/image.json" 2>/dev/null || fail "there is no image $image on this machine"
  # It never starts. An image can be without a command, so it gets one.
  container=$(docker create --network none "$image" TEST) || fail "cannot look into $image"
  docker export "$container" >"$folder/all.tar" || fail "cannot read $image"
  tar -t -f "$folder/all.tar" | grep -v '/$' >"$folder/files" || fail "cannot list the files of $image"
  tar -t -v --numeric-owner -f "$folder/all.tar" >"$folder/rights" || fail "cannot list the rights of $image"
  rm "$folder/all.tar"
  for rule in user labels licences rights secrets "${words[@]:1}"; do
    red=0
    "rule_$rule"
    if [[ $red -eq 0 ]]; then echo "ok   $name: $rule"; else all_red=1; fi
  done
  docker rm "$container" >/dev/null
  container=""
}

all_red=0
case $# in
  0)
    list=$(ci/image-names.sh) || exit 2
    for one in $list; do check_image "$one" "$one:local"; done
    ;;
  2) check_image "$1" "$2" ;;
  *) fail "usage: $0 [<name> <image>]" ;;
esac
exit "$all_red"
