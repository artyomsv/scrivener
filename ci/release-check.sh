#!/usr/bin/env bash
# The job "check" of a release (part 11, section 10.2). It builds, pushes and signs nothing.
#
#   ci/release-check.sh <new file> <tag>       the commit of the tag, which is in this folder
#   ci/release-check.sh <new file> --dry-run   the commit in this folder, as if it was released now
#   ci/release-check.sh --full-run             only checks 4 and 5 for the commit in this folder, without a
#                                              wait. Prints "commit <image commit>" when it has a candidate
#
# Each fault is one line "RED  <code>", with a sentence on stderr. At the end it writes release.json to
# the new file. A value that does not exist yet is zero there: the hashes of the files come from the job
# "publish". A dry run makes the release commit in a copy of this folder. It prints each fault as "note"
# and waits for nothing, so it can also show release.json before the first candidate exists. A line "look" is
# no fault of its own: a person reads it before the approval.
#
# Needs the whole history of master as origin/master and all tags, gh with "actions: read", git, jq,
# node, unzip and docker. No text of an answer is printed before its form is checked.
# Exit code 0: no fault, or a dry run that shows release.json. 1: a fault. 2: wrong call, or something
# cannot be read.
set -euo pipefail

repository=repos/artyomsv/scrivener
registry=ghcr.io/artyomsv/docvault
wait_minutes=15 # for all waiting together (T)
pause=${DOCVAULT_RELEASE_PAUSE:-30}
full_runs=50           # newest runs that it looks at (T)
max_bytes=$((1 << 26)) # of one download (T)
here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
foreign_scan="" # the process of the scan that runs beside the other checks
clean_up() {
  if [[ -n $foreign_scan ]]; then kill "$foreign_scan" 2>/dev/null || true; fi
  rm -rf "$work"
}
trap clean_up EXIT
unset GH_DEBUG # it would print the requests
export GIT_NO_REPLACE_OBJECTS=1
cd "$here/.."

fail() {
  echo "release-check: $1" >&2
  exit 2
}
fault() { # code, text
  echo "$mark  $1"
  echo "release-check: $2" >&2
  red=1
}
ask() { # name of the answer, address, options...
  gh api "${@:3}" "$repository/$2" >"$work/$1" 2>/dev/null || fail "GitHub gives no answer"
}
# The program for one job: its own messages go to stderr, so stdout holds only our lines.
quiet() { "$@" >&2; }

has_version() { # commit. Whether releases.json of this commit names $version
  git cat-file -e "$1:releases.json" 2>/dev/null || return 1
  git cat-file blob "$1:releases.json" | jq --exit-status --arg version "$version" \
    'any(.releases[]; .version == $version)' >/dev/null
}

# Check 1. Without the right commit no other answer means something.
check_tag() { # tag
  if [[ ! $1 =~ ^v((0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*))$ ]]; then
    fault tag_form "the tag has not the form v<version>"
    exit 1
  fi
  version=${BASH_REMATCH[1]}
  [[ $(git rev-parse --verify --quiet "refs/tags/$1^{commit}") == "$commit" ]] ||
    fail "the commit in this folder is not the one of the tag"
  if ! grep -qxF "$commit" "$work/master"; then
    fault tag_not_on_master "the commit of the tag was never the newest one of master"
    exit 1
  fi
  if ! has_version "$commit" || has_version "$commit^1"; then
    fault tag_not_release_commit "this commit did not add the version to releases.json"
    exit 1
  fi
}

# A dry run works in a copy, where it makes the release commit of the next version.
make_release_commit() {
  tree=$work/copy
  # No clean-up in the background, because this copy is deleted at the end.
  git clone --config maintenance.auto=false --quiet --shared --no-checkout . "$tree"
  git -C "$tree" checkout --quiet --detach "$commit"
  version=$(node "$tree/tools/changelog/changelog.mjs" next) || fail "there is no next version"
  quiet node "$tree/tools/changelog/changelog.mjs" release "$version" || fail "the changelog cannot be written"
  git -C "$tree" add --all
  git -C "$tree" -c core.hooksPath=/dev/null -c user.name=TEST -c user.email=TEST@invalid \
    commit --quiet --message "TEST release of a dry run"
  echo "dry run: version $version, with a release commit that exists only on this machine"
}

# Check 3. The checks of a commit can still run when the tag comes.
check_gates() {
  local options=() code=0
  [[ $dry == yes ]] || options=(--wait "$wait_minutes")
  quiet ci/merge-check.sh "${options[@]}" "$commit" || code=$?
  case $code in
    0) ;;
    1) fault gate_not_green "a required check of this commit is red or missing" ;;
    *) fail "the results of the checks cannot be read" ;;
  esac
}

# Check 4. Sets $image and $run, or gives the code of ci/find-candidate.sh.
find_candidate() {
  local code
  while true; do
    code=0
    ci/find-candidate.sh "$commit" >"$work/found" || code=$?
    [[ $code -eq 3 && $dry == no && $SECONDS -lt $((wait_minutes * 60)) ]] || break
    sleep "$pause"
  done
  if [[ $code -eq 2 ]]; then fail "the candidate cannot be read"; fi
  if [[ $code -ne 0 ]]; then
    fault "$(head -n 1 "$work/found")" "this commit has no candidate"
    return 1
  fi
  image=$(awk '$1 == "commit" { print $2 }' "$work/found")
  run=$(awk '$1 == "run" { print $2 }' "$work/found")
  # The writer of release.json reads the form of part 11, section 4.4.
  jq --raw-input --slurp '
    [splits("\r?\n") | split(" ") | select(length > 1)] as $rows
    | def named($word): [$rows[] | select(.[0] == $word) | {name: .[1], digest: .[2]}];
    ($rows[] | select(.[0] == "commit")[1]) as $commit
    | ($rows[] | select(.[0] == "run")) as $run
    | {candidateVersion: 1, commit: $commit, run: ($run[1] | tonumber), attempt: ($run[2] | tonumber),
        images: [named("image")[] + {builtFrom: $commit}], bases: named("base"),
        checks: {scan: "passed", imageRules: "passed", stack: "passed", browser: "passed"}}' \
    "$work/found" >"$work/candidate.json" || fail "the candidate has a wrong form"
}

# Loads the artifacts of one run with this name, the newest first: <file> for each one.
load_artifacts() { # run, name
  local id bytes hash
  ask artifacts "actions/runs/$1/artifacts?name=$2&per_page=100"
  jq --raw-output --arg name "$2" '.artifacts | sort_by(-.id)[]
    | select(.name == $name and .expired == false)
    | select((.digest | tostring | test("\\Asha256:[0-9a-f]{64}\\z")) and ([.id, .size_in_bytes] | all(type == "number")))
    | "\(.id) \(.size_in_bytes) \(.digest)"' "$work/artifacts" | tr -d '\r' >"$work/list" ||
    fail "GitHub gives a wrong list of artifacts"
  while read -r id bytes hash <&3; do
    [[ $bytes -le $max_bytes ]] || continue
    ask "zip.$id" "actions/artifacts/$id/zip"
    [[ sha256:$(sha256sum <"$work/zip.$id" | cut -d ' ' -f 1) == "$hash" ]] || continue
    echo "$work/zip.$id"
  done 3<"$work/list"
}

# Check 5. The run belongs to the newest master, so only full-run.json names the commit.
check_full_run() {
  local id attempt zip answer state=missing
  ask nightly "actions/workflows/nightly.yml/runs?branch=master&per_page=$full_runs"
  ci/trusted-runs.sh nightly.yml <"$work/nightly" >"$work/nightly.own" 2>/dev/null ||
    fail "the full runs cannot be read"
  while read -r _ id attempt _ <&4; do
    for zip in $(load_artifacts "$id" full-run); do
      # Nothing is unpacked into a folder, so a name in the ZIP file is never a path here.
      answer=$(unzip -p "$zip" full-run.json 2>/dev/null | jq --raw-output --arg commit "$image" \
        --argjson run "$id" --argjson attempt "$attempt" --slurpfile candidate "$work/candidate.json" '
        def digests: if type == "array" then map({name, digest}) | sort else null end;
        if .fullRunVersion != 1 or .commit != $commit or .run != $run or .attempt != $attempt then "other"
        elif (.areas | length == 0 or any(.[]; . != "success")) then "other"
        elif (.images | digests) == ($candidate[0].images | digests) then "good"
        else "digests" end' 2>/dev/null) || answer=other
      case $answer in
        good)
          full_run=$id
          return
          ;;
        digests) state=digests ;;
      esac
    done
  done 4<"$work/nightly.own"
  if [[ $state == digests ]]; then
    fault full_run_other_digests "the full run of the image commit tested other images. Start one: gh workflow run nightly.yml -f commit=$image"
  else
    fault full_run_missing "the image commit has no green full run. Start one: gh workflow run nightly.yml -f commit=$image"
  fi
}

# Check 6, first half. Asked without a login, as a deployment does it.
check_digests() {
  local word name digest
  mkdir "$work/no-login"
  while read -r word name digest <&3; do
    [[ $word == image ]] || continue
    DOCKER_CONFIG=$work/no-login docker manifest inspect "$registry/$name@$digest" >/dev/null 2>&1 ||
      fault digest_missing "the image $name of the candidate cannot be read without a login"
  done 3<"$work/found"
}

# Check 6, second half: the parts lists of the candidate with the newest scanner database. An old one is no result.
check_parts() {
  local zip names name code=0 files=()
  zip=$(load_artifacts "$run" "parts-lists-$image" | head -n 1)
  names=$(awk '$1 == "image" { print $2 ".cdx.json" }' "$work/found" | sort)
  if [[ -z $zip || $(unzip -Z1 "$zip" 2>/dev/null | sort) != "$names" ]]; then
    fault parts_list_missing "the candidate has not one parts list for each image"
    return
  fi
  mkdir "$work/parts"
  for name in $names; do
    unzip -p "$zip" "$name" >"$work/parts/$name" || fail "a parts list cannot be read"
    files+=("$work/parts/$name")
  done
  quiet ci/image-scan.sh sbom "${files[@]}" || code=$?
  case $code in
    0) ;;
    1) fault finding_blocks "a part of an image has a known fault with a repair" ;;
    *) fail "the scan of the parts lists did not run" ;;
  esac
}

# Check 6 for the images of other makers in deploy/images.lock of this commit. It loads them, which needs more
# time than all other checks, so it starts first and runs beside them.
start_foreign() {
  ci/image-scan.sh foreign "$work/foreign" "$work/foreign-unrepaired" "$work/foreign-scanned" >"$work/foreign-log" 2>&1 &
  foreign_scan=$!
}

# The images that release.json will name, because the local stack or the chart starts them. They do not come
# from the list of the scan: an image that is missing there would be missing here too.
# shellcheck disable=SC2016 # The names in the text are those of Node.
started_images() {
  node --input-type=module --eval 'import { readForeignImages } from "./tools/release/sources.mjs";
    for (const { name, repository, digest } of readForeignImages(process.cwd(), "HEAD")) console.log(`${name} ${repository}@${digest}`);'
}

# Waits for the scan and reads it. A HIGH fault stops nothing, because often only the maker can repair it (part
# 09, section 6). A CRITICAL one without a repaired version is only shown, for the person who approves the
# release.
check_foreign() {
  local code=0 name open=$work/foreign unrepaired=$work/foreign-unrepaired scanned=$work/foreign-scanned
  wait "$foreign_scan" || code=$?
  foreign_scan=""
  cat "$work/foreign-log" >&2
  [[ $code -le 1 ]] || fail "the scan of the images of other makers did not run"
  [[ -f $open && -f $unrepaired && -f $scanned ]] || fail "the scan of the images of other makers wrote no list"
  started_images >"$work/started" || fail "nobody knows which images of other makers a stack starts"
  [[ -s $work/started ]] || fail "nobody knows which images of other makers a stack starts"
  while read -r name; do
    grep -qxF -- "$name" "$scanned" || fail "the scan of the images of other makers did not look at ${name%% *}"
  done <"$work/started"
  echo "look  scanned images of other makers: $(cut -d ' ' -f 1 "$scanned" | sort | paste -sd ' ')"
  awk '$1 == "foreign" && $3 == "-" {
    print "look  " $2 ": only its packages were scanned. Nobody looked for faults of the program itself" }' ci/image-programs
  # The lines are made for a person. In another form, a CRITICAL fault would look like none.
  if grep -vqE '^(CRITICAL|HIGH) in `|^[0-9]+ more lines are missing here\.' "$open" || grep -vq '^CRITICAL in `' "$unrepaired"; then
    fail "the scan of the images of other makers wrote a line in a form that nobody knows"
  fi
  if [[ $code -eq 1 ]]; then
    fault foreign_exception_bad "an entry in ci/exceptions/foreign-images.yaml is bad, has ended or is not needed any more"
    # The fault of an entry that has ended is not in the list of open faults.
    sed -n 's|^RED  ci/exceptions/foreign-images.yaml: |look  exception |p' "$work/foreign-log"
  fi
  if grep -q '^CRITICAL in ' "$open"; then
    fault foreign_critical "an image of another maker has a known CRITICAL fault with a repair: $(grep -c '^CRITICAL in ' "$open")"
    sed -n '/^CRITICAL in /s/^/look  /p' "$open"
  fi
  if [[ -s $unrepaired ]]; then
    echo "look  Nobody has repaired these CRITICAL faults yet. They stop nothing:"
    sed 's/^/look  /' "$unrepaired"
  fi
}

# Check 8. Only published releases count: a draft can still be deleted.
check_version() {
  ask releases "releases?per_page=100" --paginate
  jq --slurp --raw-output 'add // [] | .[] | select(.draft == false) | .tag_name
    | select(test("\\Av[0-9]+\\.[0-9]+\\.[0-9]+\\z")) | ltrimstr("v")' "$work/releases" |
    tr -d '\r' >"$work/versions" || fail "the published releases cannot be read"
  if grep -qxF "$version" "$work/versions"; then
    fault version_used "this version is already published"
  elif [[ $({ cat "$work/versions" && echo "$version"; } | sort -V | tail -n 1) != "$version" ]]; then
    fault version_not_greater "a published version is greater"
  fi
}

# Check 7. The writer calculates the way back and takes the stricter class of releases.json.
write_release_json() {
  local options=(--dry-run)
  [[ -z $image ]] || options+=(--candidate "$work/candidate.json")
  [[ -z $full_run ]] || options+=(--full-run "$full_run")
  if ! node "$tree/tools/release/release-json.mjs" write "$version" "${options[@]}" >"$work/release.json"; then
    # Also a dry run is red then, because it has nothing to show.
    mark=RED dry=no
    fault release_json_refused "release.json cannot be written, so the way back is not known"
    return
  fi
  cp "$work/release.json" "$new_file"
}

[[ $* == --full-run ]] || [[ $# -eq 2 && -n $1 && ! -e $1 ]] || fail "usage: $0 <new file> <tag>|--dry-run, or $0 --full-run"
new_file=$1
dry=no mark=RED red=0 tree=. version="" image="" run="" full_run=""
if [[ ${2:-} == --dry-run ]]; then dry=yes mark=note; fi
[[ $(git rev-parse --is-shallow-repository) == false ]] || fail "this folder has not the whole history of master"
git rev-list --first-parent refs/remotes/origin/master -- >"$work/master" 2>/dev/null || fail "there is no origin/master"
commit=$(git rev-parse HEAD)

if [[ $1 == --full-run ]]; then
  dry=yes
  if find_candidate; then
    echo "commit $image"
    check_full_run
  fi
  exit "$red"
fi

if [[ $dry == yes ]]; then make_release_commit; else check_tag "$2"; fi
start_foreign
# Check 2
quiet node "$tree/tools/changelog/changelog.mjs" check-release "$version" ||
  fault changelog_wrong "CHANGELOG.md and releases.json do not agree about this version"
check_version
check_gates
if find_candidate; then
  check_full_run
  check_digests
fi
# Before the scan of the parts lists, because both load the same scanner.
check_foreign
if [[ -n $image ]]; then check_parts; fi
write_release_json

if [[ $red -eq 0 ]]; then echo "release-check: version $version has no fault"; fi
[[ $red -eq 0 || $dry == yes ]]
