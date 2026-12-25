#!/usr/bin/env bash
# Checks a release before a deployment changes anything (part 11, section 11.2). A deployment runs
# its own reviewed copy of this one file: a script that comes with the release would check itself.
#
#   ci/release-verify.sh <folder> <public key>
#   ci/release-verify.sh <folder> <public key> --running <release.json of the running version>
#   ci/release-verify.sh <folder> <public key> --running <file> --way-back
#
# <folder> holds all files of the release and nothing else. <public key> is a file with one line,
# "ssh-ed25519 <key>" or "sk-ssh-ed25519@openssh.com <key>" for a key in hardware.
# --way-back is for an older version. Without it an old, signed and weak version is refused.
#
# Exit code 0: prints "version <X.Y.Z>", and with --running also "way_back <class>", the way back
# between these two versions. 1: prints "refused <code>" to the error output. 2: wrong use, or a
# program is missing. Needs bash 4.4, jq 1.6, ssh-keygen 8.2 and the core programs. No network, no
# Git and no clone.
set -euo pipefail
shopt -s dotglob nullglob
export LC_ALL=C

# A signature for another purpose with the same key is no signature of a release.
namespace=docvault-release

wrong_use() {
  echo "release-verify: $1" >&2
  exit 2
}

refuse() { # code
  echo "refused $1" >&2
  exit 1
}

# The form of release.json, the same as in deploy/release/release-v1.schema.json. A text is a
# pattern for the whole value, 0 is a whole number, true is a yes or no, a list is [part, minimum].
# shellcheck disable=SC2016 # The names with "$" belong to jq.
form='
def number: "(?:0|[1-9][0-9]*)";
def version: "\(number)\\.\(number)\\.\(number)";
def pack_version: "\(number)(?:\\.\(number)){1,2}";
def hash: "[0-9a-f]{64}";
def digest: "sha256:\(hash)";
def name: "(?=.{1,100}\\z)[a-z][a-z0-9-]*";
def repository: "(?=.{1,200}\\z)(?:docker\\.io|ghcr\\.io|quay\\.io)(?:/[a-z0-9][a-z0-9._-]*)+";
def setting: "(?=.{1,100}\\z)[A-Za-z][A-Za-z0-9_-]*(?:\\.[A-Za-z0-9_-]+)*";
def list: "[a-z][a-z0-9-]*\\.cdx\\.json";
def format: { writes: 0, reads: 0 };
def rules: {
  manifestVersion: 0,
  product: "docvault",
  version: version,
  commit: hash,
  imageCommit: hash,
  createdAt: "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z",
  platform: "linux/amd64",
  images: [{ name: name, repository: repository, digest: digest, sbom: list }, 1],
  foreignImages: [{ name: name, repository: repository, digest: digest }, 1],
  chart: { file: "docvault-\(version)\\.tgz", version: version, sha256: hash },
  files: [{
    name: "smoke\\.sh|docvault-[0-9]+\\.[0-9]+\\.[0-9]+\\.tgz|\(list)", sha256: hash
  }, 1],
  database: { schemaBefore: 0, schemaAfter: 0, oldestAppSchema: 0, emptyDatabaseOnly: true },
  formats: {
    lockedRecords: [{ type: "(?=.{1,100}\\z)[a-z][a-z0-9_-]*", writes: 0, reads: 0 }, 0],
    backup: format,
    jobContract: format
  },
  packs: [{ id: name, version: pack_version }, 0],
  upgrade: {
    from: version,
    kinds: ["none|config|migration|format", 1],
    wayBack: "previous-images|restore|forward-only",
    newRequiredValues: [setting, 0],
    newRequiredSecrets: [setting, 0]
  },
  proof: { candidateRun: 0, fullRun: 0 }
};

def is($rule): type == "string" and test("\\A(?:\($rule))\\z");
def fits($rule):
  . as $value
  | ($rule | type) as $kind
  | if $kind == "string" then is($rule)
    elif $kind == "number" then
      type == "number" and . >= 0 and . == floor and . <= 9007199254740991
    elif $kind == "boolean" then type == "boolean"
    elif $kind == "array" then
      type == "array" and length >= $rule[1] and (unique | length) == length
      and all(.[]; fits($rule[0]))
    else
      type == "object" and keys == ($rule | keys)
      and all($rule | keys[]; . as $key | $value[$key] | fits($rule[$key]))
    end;
def field($path): try getpath($path) catch null;

# One part of the file names another one, and both must say the same.
def agrees:
  [.files[].name] as $names
  | .chart.version == .version
  and .chart.file == "docvault-\(.version).tgz"
  and (.chart as $chart | any(.files[]; . == { name: $chart.file, sha256: $chart.sha256 }))
  and ($names | unique | length) == ($names | length)
  and ([.images[].name] | unique | length) == (.images | length)
  and ([.formats.lockedRecords[].type] | unique | length) == (.formats.lockedRecords | length)
  and all(.images[].sbom; IN($names[]))
  and (.upgrade.kinds | length == 1 or all(. != "none"));

# The faults with an own code come first, so the answer is not only "a wrong form".
if length != 1 or (.[0] | type) != "object" then "form_not_valid"
else .[0]
  | if .manifestVersion != 1 then "manifest_version_unknown"
    elif all(.commit, .imageCommit; is(hash)) | not then "commit_not_full"
    elif all(.images[]?, .foreignImages[]?;
      (field(["digest"]) | is(digest)) and (field(["repository"]) | is("[^:@]*"))) | not
    then "image_not_by_digest"
    elif any(field(["proof", "candidateRun"]), field(["proof", "fullRun"]); . == 0)
    then "run_missing"
    elif (fits(rules) and agrees) | not then "form_not_valid"
    else "good" end
end'

# "older" and "newer" are the two versions of this update, so the answer is the same in both
# directions. A chosen stricter class of the newer version stays.
# shellcheck disable=SC2016 # The names with "$" belong to jq.
way_back='
$older[0] as $old | $newer[0] as $new
| ["previous-images", "restore", "forward-only"] as $classes
| (all($new.formats.lockedRecords[]; . as $one
    | any($old.formats.lockedRecords[]; .type == $one.type and .reads >= $one.writes))
  and $old.formats.backup.reads >= $new.formats.backup.writes
  and $old.formats.jobContract.reads >= $new.formats.jobContract.writes) as $readable
| (if $readable and $old.database.schemaAfter >= $new.database.oldestAppSchema
  then 0 else 1 end) as $calculated
| $classes[[$calculated, ($new.upgrade.wayBack | . as $name | $classes | index($name))] | max]'

code_of() { # file. The code of the first fault in its form, or "good"
  jq --slurp --raw-output "$form" "$1" 2>/dev/null || echo form_not_valid
}

compare() { # Prints -1, 0 or 1 for the version of the release beside the running one
  jq --null-input --slurpfile new "$release" --slurpfile old "$running" '
    def numbers: .[0].version | split(".") | map(tonumber);
    ($new | numbers) as $a | ($old | numbers) as $b
    | if $a < $b then -1 elif $a == $b then 0 else 1 end'
}

check_signature() { # file with the public key
  local line type key
  [[ -f $1 ]] || wrong_use "the file with the public key is missing"
  line=$(sed -e 's/\r$//' -e '/^[[:space:]]*\(#.*\)\{0,1\}$/d' "$1")
  [[ -n $line && $line != *$'\n'* ]] || wrong_use "the file must hold exactly one public key"
  [[ $line =~ ^(ssh-ed25519|sk-ssh-ed25519@openssh\.com)\ ([A-Za-z0-9+/]+=*)(\ .*)?$ ]] ||
    wrong_use "the file does not hold an Ed25519 public key"
  type=${BASH_REMATCH[1]}
  key=${BASH_REMATCH[2]}
  echo "release namespaces=\"$namespace\" $type $key" >"$work/signers"
  ssh-keygen -Y verify -f "$work/signers" -I release -n "$namespace" \
    -s "$work/release.json.sig" <"$release" >/dev/null 2>&1 || refuse signature_not_valid
}

check_files() {
  local rows sha256 name path actual
  local -A wanted=(["release.json"]=- ["release.json.sig"]=-)
  rows=$(jq --raw-output '.files[] | "\(.sha256) \(.name)"' "$release")
  while read -r sha256 name; do wanted[$name]=$sha256; done <<<"$rows"
  for path in "$folder"/*; do
    [[ -n ${wanted[${path##*/}]:-} ]] || refuse file_unknown
  done
  for name in "${!wanted[@]}"; do
    [[ -f $folder/$name && ! -L $folder/$name ]] || refuse file_missing
  done
  for name in "${!wanted[@]}"; do
    [[ ${wanted[$name]} != - ]] || continue
    actual=$(sha256sum <"$folder/$name")
    [[ ${actual%% *} == "${wanted[$name]}" ]] || refuse file_changed
  done
}

check_running() {
  local order older=$running newer=$release
  [[ $(code_of "$running") == good ]] || refuse running_not_valid
  order=$(compare)
  if [[ $back == yes ]]; then
    [[ $order == -1 ]] || refuse version_not_older
    older=$release
    newer=$running
  else
    [[ $order == 1 ]] || refuse version_not_newer
  fi
  class=$(jq --null-input --raw-output --slurpfile older "$older" --slurpfile newer "$newer" \
    "$way_back")
}

[[ $# -ge 2 ]] || wrong_use "give the folder of the release and the file with the public key"
folder=$1
public_key=$2
shift 2
running=""
back=no
class=""
while [[ $# -gt 0 ]]; do
  case $1 in
    --running)
      [[ -z $running && -f ${2:-} ]] || wrong_use "--running needs one file that exists"
      running=$2
      shift 2
      ;;
    --way-back)
      back=yes
      shift
      ;;
    *) wrong_use "an unknown option" ;;
  esac
done
[[ $back == no || -n $running ]] || wrong_use "--way-back needs --running"
[[ -d $folder ]] || wrong_use "the folder of the release is missing"
for program in jq ssh-keygen sha256sum mktemp; do
  command -v "$program" >/dev/null || wrong_use "the program $program is missing"
done

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
# All checks read this copy, so nobody can change the file between two of them.
release=$work/release.json
for file in release.json release.json.sig; do
  [[ -f $folder/$file && ! -L $folder/$file ]] || refuse file_missing
  cp "$folder/$file" "$work/$file"
done
if [[ -n $running ]]; then
  cp "$running" "$work/running.json"
  running=$work/running.json
fi

check_signature "$public_key"
code=$(code_of "$release")
[[ $code == good ]] || refuse "$code"
check_files
[[ -z $running ]] || check_running

echo "version $(jq --raw-output .version "$release")"
[[ -z $class ]] || echo "way_back $class"
