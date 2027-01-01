#!/usr/bin/env bash
# Tests ci/release-check.sh without GitHub, a registry and a scanner. The files of this commit are a new
# small repository, with the real tools for the changelog and release.json. Small programs with TEST-
# answers stand for gh, docker, ci/merge-check.sh, ci/find-candidate.sh and ci/image-scan.sh.
# Then each planted fault in a copy of the script must turn the named case red. Needs bash, git, jq,
# node, zip and unzip.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold texts like "$image".
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
script=${SCRIPT:-$(dirname "$self")/release-check.sh}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
answers=$work/answers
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
. "$(dirname "$self")/planted-faults.sh"

export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=TEST GIT_AUTHOR_EMAIL=TEST@invalid GIT_COMMITTER_NAME=TEST GIT_COMMITTER_EMAIL=TEST@invalid
export DOCVAULT_RELEASE_PAUSE=0 TEST_ANSWERS=$answers

save() { # repository. One commit with all changes. Prints its ID
  git -C "$1" add -A
  git -C "$1" commit -q -m TEST
  git -C "$1" rev-parse HEAD
}
digest() { # one sign
  printf 'sha256:%064d' 0 | tr 0 "$1"
}

# Makes $work/good once: "image" is the commit before the release, "release" the one that adds the
# version, "later" has one more document, "side" is not on master.
make_repository() {
  local good=$work/good name number=0
  git init -q --object-format=sha256 -b master "$good"
  git -C "$(dirname "$self")/.." archive HEAD | tar -x -C "$good"
  cp "$script" "$good/ci/release-check.sh"
  cp "$(dirname "$self")/trusted-runs.sh" "$good/ci/"
  cat >"$good/ci/merge-check.sh" <<'EOF'
#!/usr/bin/env bash
echo "$*" >>"$TEST_ANSWERS/merge-check.calls"
# "beside": the gates end only when the scan has started, and the scan only when the gates have.
if [[ -f $TEST_ANSWERS/beside ]]; then
  for _ in {1..100}; do [[ -f $TEST_ANSWERS/foreign.started ]] && break || sleep 0.1; done
  [[ -f $TEST_ANSWERS/foreign.started ]] || exit 2
fi
exit "$(cat "$TEST_ANSWERS/gates")"
EOF
  # "running" holds how many times the build still runs.
  cat >"$good/ci/find-candidate.sh" <<'EOF'
#!/usr/bin/env bash
running=$(cat "$TEST_ANSWERS/running")
if [[ $running -gt 0 ]]; then
  echo $((running - 1)) >"$TEST_ANSWERS/running"
  echo build_runs
  exit 3
fi
cat "$TEST_ANSWERS/candidate"
grep -q '^commit ' "$TEST_ANSWERS/candidate"
EOF
  cat >"$good/ci/image-scan.sh" <<'EOF'
#!/usr/bin/env bash
if [[ $1 == foreign && $# -eq 4 ]]; then
  touch "$TEST_ANSWERS/foreign.started"
  if [[ -f $TEST_ANSWERS/beside ]]; then
    for _ in {1..100}; do [[ -f $TEST_ANSWERS/merge-check.calls ]] && break || sleep 0.1; done
    [[ -f $TEST_ANSWERS/merge-check.calls ]] || exit 2
  fi
  if [[ -f $TEST_ANSWERS/foreign ]]; then cp "$TEST_ANSWERS/foreign" "$2"; fi
  cp "$TEST_ANSWERS/unrepaired" "$3"
  cp "$TEST_ANSWERS/foreign-scanned" "$4"
  cat "$TEST_ANSWERS/foreign-words"
  exit "$(cat "$TEST_ANSWERS/foreign-scan")"
fi
shift
for file in "$@"; do basename "$file"; done >"$TEST_ANSWERS/scanned"
exit "$(cat "$TEST_ANSWERS/scan")"
EOF
  image=$(save "$good")
  version=$(node "$good/tools/changelog/changelog.mjs" next)
  node "$good/tools/changelog/changelog.mjs" release "$version" >/dev/null
  release=$(save "$good")
  echo TEST >"$good/docs/TEST-later.md"
  later=$(save "$good")
  git -C "$good" checkout -q -b TEST-side "$release"
  echo TEST >"$good/docs/TEST-side.md"
  side=$(save "$good")
  git -C "$good" checkout -q master
  git -C "$good" update-ref refs/remotes/origin/master "$later"
  names=$("$good/ci/image-names.sh")
  for name in $names; do
    number=$((number + 1))
    echo "image $name $(digest "$number")"
  done >"$work/images"
}

mkdir -p "$work/bin"
cat >"$work/bin/gh" <<'EOF'
#!/usr/bin/env bash
address=${*: -1}
address=${address#repos/artyomsv/scrivener/}
case $address in
  releases\?*) file=releases ;;
  actions/workflows/nightly.yml/runs\?branch=master\&*) file=nightly ;;
  actions/runs/2/artifacts\?name=full-run\&*) file=full-run.list ;;
  actions/runs/1/artifacts\?name=parts-lists-*) file=parts.list ;;
  actions/artifacts/*/zip) file=${address#actions/artifacts/} file=${file%/zip}.zip ;;
  *) exit 1 ;;
esac
for word in "$@"; do [[ ! $word =~ ^repos/ ]] || [[ $word == *"$address" ]] || exit 1; done
exec cat "$TEST_ANSWERS/$file"
EOF
cat >"$work/bin/docker" <<'EOF'
#!/usr/bin/env bash
[[ "$1 $2" == "manifest inspect" && -d $DOCKER_CONFIG && $3 == ghcr.io/artyomsv/docvault/*@sha256:* ]] || exit 1
! grep -qxF "$3" "$TEST_ANSWERS/no-image" 2>/dev/null
EOF
chmod +x "$work/bin/"*

artifact() { # name of the list, name of the artifact, number, ZIP file
  cp "$4" "$answers/$3.zip"
  jq --null-input --arg name "$2" --argjson id "$3" --argjson bytes "$(wc -c <"$4")" \
    --arg digest "sha256:$(sha256sum <"$4" | cut -d ' ' -f 1)" \
    '{artifacts: [{$id, $name, expired: false, size_in_bytes: $bytes, $digest}]}' >"$answers/$1"
}
full_run() { # jq filter that changes full-run.json
  rm -f "$work/full-run.json" "$work/full.zip"
  jq --raw-input --null-input --arg commit "$image" '
    [inputs | split(" ") | {name: .[1], digest: .[2]}] as $images
    | {fullRunVersion: 1, $commit, run: 2, attempt: 1, $images, areas: {"TEST-area": "success"}, unstable: []}
    | '"${1:-.}" "$work/images" >"$work/full-run.json"
  (cd "$work" && zip -q full.zip full-run.json)
  artifact full-run.list full-run 20 "$work/full.zip"
}
parts() { # image...
  local name
  rm -rf "$work/parts" "$work/parts.zip"
  mkdir "$work/parts"
  for name in "$@"; do echo '{"TEST": 1}' >"$work/parts/$name.cdx.json"; done
  (cd "$work/parts" && zip -q ../parts.zip ./*.cdx.json)
  artifact parts.list "parts-lists-$image" 10 "$work/parts.zip"
}

# Everything is right. A case then changes one answer.
reset() {
  rm -rf "$answers"
  mkdir "$answers"
  echo 0 | tee "$answers/gates" "$answers/scan" "$answers/foreign-scan" >"$answers/running"
  echo 'HIGH in `TEST 0.0.0`: `TEST-part 0.0.0: TEST-ADVISORY-0000, HIGH, fixed in 0.0.1`' >"$answers/foreign"
  : >"$answers/unrepaired"
  : >"$answers/foreign-words"
  awk '$1 ~ /^(postgres|seaweedfs|keycloak|clamav)$/ { print $1, $3 }' "$work/good/deploy/images.lock" >"$answers/foreign-scanned"
  { printf 'commit %s\nrun 1 1\n' "$image" && cat "$work/images"; } >"$answers/candidate"
  echo '[{"tag_name": "v0.0.1", "draft": false}, {"tag_name": "TEST", "draft": false}]' >"$answers/releases"
  jq --null-input --arg commit "$later" '{workflow_runs: [{id: 2, run_attempt: 1, status: "completed",
    conclusion: "success", path: ".github/workflows/nightly.yml", event: "schedule", head_branch: "master",
    head_sha: $commit, created_at: "1970-01-01T00:00:00Z", repository: {full_name: "artyomsv/scrivener"},
    head_repository: {full_name: "artyomsv/scrivener"}}]}' >"$answers/nightly"
  full_run
  # shellcheck disable=SC2086 # one word for each image
  parts $names
}

# Prints the exit code and the codes, for example "1 gate_not_green".
check() { # commit, tag or --dry-run, name of the tag
  local code=0
  git -C "$work/good" checkout -q --detach "$1"
  git -C "$work/good" tag -d "${3:-v$version}" >/dev/null 2>&1 || true
  [[ $2 == --dry-run ]] || git -C "$work/good" tag "$2" "$1"
  rm -f "$work/release.json"
  PATH="$work/bin:$PATH" "$work/good/ci/release-check.sh" "$work/release.json" "$2" \
    >"$work/out" 2>"$work/messages" || code=$?
  [[ $2 == --dry-run ]] || git -C "$work/good" tag -d "$2" >/dev/null
  echo "$code$(sed -nE 's/^(RED|note)  / /p' "$work/out" | tr -d '\n')"
}
released() { check "$release" "v$version"; }

test_tag() {
  reset
  same "a good release" 0 "$(released)"
  same "a good release: release.json names the digests, the candidate and the full run" \
    "$version $release $image $(digest 1) 1 2" \
    "$(jq --raw-output '[.version, .commit, .imageCommit, .images[0].digest, .proof.candidateRun, .proof.fullRun] | join(" ")' "$work/release.json")"
  # shellcheck disable=SC2086 # one word for each image
  same "a good release: each image has its list scanned" "$(printf '%s.cdx.json\n' $names | sort)" "$(sort "$answers/scanned")"
  same "a good release waits for the gates" "--wait 15 $release" "$(cat "$answers/merge-check.calls")"
  same "a tag outside master" "1 tag_not_on_master" "$(check "$side" "v$version")"
  same "a tag one commit after the release commit" "1 tag_not_release_commit" "$(check "$later" "v$version")"
  same "a tag before the release commit" "1 tag_not_release_commit" "$(check "$image" "v$version")"
  same "a tag with another version" "1 tag_not_release_commit" "$(check "$release" v9.9.9)"
  same "a tag with another form" "1 tag_form" "$(check "$release" v1.0)"
}
test_gates() {
  reset
  echo 1 >"$answers/gates"
  same "a red gate" "1 gate_not_green" "$(released)"
  echo 2 >"$answers/gates"
  same "gates that cannot be read are no fault of the release" 2 "$(released)"
  reset
  echo 2 >"$answers/running"
  same "a build that still runs is waited for" 0 "$(released)"
  echo run_failed >"$answers/candidate"
  same "no candidate gives its own code" "1 run_failed" "$(released)"
}
test_full_run() {
  reset
  full_run '.images[0].digest = "sha256:TEST"'
  same "a full run with other digests" "1 full_run_other_digests" "$(released)"
  full_run '.images = null'
  same "a full run that built its own images" "1 full_run_other_digests" "$(released)"
  full_run '.commit = "TEST"'
  same "a full run of another commit" "1 full_run_missing" "$(released)"
  full_run '.attempt = 2'
  same "a result of another attempt" "1 full_run_missing" "$(released)"
  full_run '.areas["TEST-b"] = "skipped"'
  same "a full run with a skipped area" "1 full_run_missing" "$(released)"
  full_run
  echo TEST >>"$answers/20.zip"
  same "a changed download" "1 full_run_missing" "$(released)"
  reset
  jq '.workflow_runs[0].head_repository.full_name = "TEST/scrivener"' "$answers/nightly" >"$work/nightly"
  cp "$work/nightly" "$answers/nightly"
  same "a full run of a fork" "1 full_run_missing" "$(released)"
}
# For ci/release-pr.sh
ask_full_run() { # commit. Prints the exit code and all lines
  local code=0
  git -C "$work/good" checkout -q --detach "$1"
  PATH="$work/bin:$PATH" "$work/good/ci/release-check.sh" --full-run >"$work/out" 2>/dev/null || code=$?
  echo "$code $(paste -sd ' ' "$work/out")"
}
test_ask() {
  reset
  same "only the full run: green" "0 commit $image" "$(ask_full_run "$later")"
  same "only the full run: no other check starts" "no no" \
    "$([[ -e $answers/merge-check.calls ]] && echo yes || echo no) $([[ -e $answers/scanned ]] && echo yes || echo no)"
  full_run '.commit = "TEST"'
  same "only the full run: missing" "1 commit $image RED  full_run_missing" "$(ask_full_run "$later")"
  echo 1 >"$answers/running"
  same "only the full run: a build that still runs is not waited for" "1 RED  build_runs" "$(ask_full_run "$later")"
}
test_images() {
  reset
  echo "ghcr.io/artyomsv/docvault/$(head -n 1 <<<"$names")@$(digest 1)" >"$answers/no-image"
  same "an image that does not exist" "1 digest_missing" "$(released)"
  reset
  echo 1 >"$answers/scan"
  same "a finding of today" "1 finding_blocks" "$(released)"
  echo 2 >"$answers/scan"
  same "a scan that did not run is no result" 2 "$(released)"
  reset
  parts "$(head -n 1 <<<"$names")"
  same "a missing parts list" "1 parts_list_missing" "$(released)"
  echo '{"artifacts": []}' >"$answers/parts.list"
  same "no parts lists" "1 parts_list_missing" "$(released)"
}
test_foreign() {
  reset
  same "a HIGH fault in an image of another maker" 0 "$(released)"
  same "a person sees which images of other makers were scanned" \
    "look  scanned images of other makers: clamav keycloak postgres seaweedfs" "$(grep '^look  scanned' "$work/out")"
  same "a person sees for which image nobody looked at the program itself" \
    "look  clamav: only its packages were scanned. Nobody looked for faults of the program itself" \
    "$(grep 'only its packages' "$work/out")"
  echo 'CRITICAL in `TEST 0.0.0`: `TEST-part 0.0.0: TEST-ADVISORY-0001, CRITICAL, fixed in 0.0.1`' >>"$answers/foreign"
  same "a CRITICAL fault in an image of another maker" "1 foreign_critical" "$(released)"
  same "a CRITICAL fault in an image of another maker: the sentence says how many" 1 \
    "$(grep -c 'known CRITICAL fault with a repair: 1$' "$work/messages")"
  same "a CRITICAL fault in an image of another maker: a person sees which one" 1 \
    "$(grep -c '^look  CRITICAL in .*TEST-ADVISORY-0001' "$work/out")"
  same "a dry run only notes a CRITICAL fault" "0 foreign_critical" "$(check "$image" --dry-run)"
  : >"$answers/foreign"
  same "no fault in an image of another maker" 0 "$(released)"
  echo '3 more lines are missing here. The log of the run has all of them' >"$answers/foreign"
  same "a long list that was cut" 0 "$(released)"
  : >"$answers/foreign"
  echo 'CRITICAL in `TEST 0.0.0`: `TEST-part 0.0.0: TEST-ADVISORY-0002, CRITICAL, no fixed version`' >"$answers/unrepaired"
  same "a CRITICAL fault that nobody has repaired stops nothing, and a person sees it" "0 4 1" \
    "$(released) $(grep -c '^look  ' "$work/out") $(grep -c '^look  CRITICAL in .*TEST-ADVISORY-0002' "$work/out")"
  : >"$answers/unrepaired"
  echo 1 >"$answers/foreign-scan"
  printf '%s\n' 'RED  ci/exceptions/foreign-images.yaml: TEST-ADVISORY-0003@0.0.0 in TEST: ended on 1970-01-01' \
    'ok   TEST: TEST-part 0.0.0: TEST-ADVISORY-0003, CRITICAL, fixed in 0.0.1. Exception until 1970-01-01' >"$answers/foreign-words"
  same "a bad exception for an image of another maker" "1 foreign_exception_bad" "$(released)"
  same "a bad exception for an image of another maker: the sentence names the file" 1 \
    "$(grep -c 'ci/exceptions/foreign-images.yaml is bad, has ended' "$work/messages")"
  same "a bad exception for an image of another maker: a person sees which one" \
    "look  exception TEST-ADVISORY-0003@0.0.0 in TEST: ended on 1970-01-01" "$(grep 'TEST-ADVISORY-0003' "$work/out" || true)"
  echo 0 >"$answers/foreign-scan"
  echo 'TEST-ADVISORY-0001 (CRITICAL) in TEST 0.0.0' >"$answers/foreign"
  same "a line in another form is no result" "2 1" "$(released) $(grep -c 'in a form that nobody knows' "$work/messages")"
  rm "$answers/foreign"
  same "a scan that wrote no list is no result" "2 1" "$(released) $(grep -c 'wrote no list' "$work/messages")"
  : >"$answers/foreign"
  echo 2 >"$answers/foreign-scan"
  same "a scan of the images of other makers that did not run is no result" 2 "$(released)"
  same "a scan of the images of other makers that did not run says so" 1 \
    "$(grep -c 'the scan of the images of other makers did not run' "$work/messages")"
  same "a scan that did not run is no result in a dry run too" 2 "$(check "$image" --dry-run)"
  reset
  : >"$answers/foreign"
  sed -i '/^postgres /!d' "$answers/foreign-scanned"
  same "only one of the four images was scanned" "2 1" \
    "$(released) $(grep -c 'did not look at seaweedfs$' "$work/messages")"
  : >"$answers/foreign-scanned"
  same "a scan that looked at no image" 2 "$(released)"
  reset
  sed -i 's/@sha256:/&0/' "$answers/foreign-scanned"
  same "a scan that looked at another version of the images" 2 "$(released)"
  reset
  touch "$answers/beside"
  same "the scan of the images of other makers runs beside the gates" 0 "$(released)"
  reset
  echo no_candidate >"$answers/candidate"
  echo 'CRITICAL in `TEST 0.0.0`: `TEST-part 0.0.0: TEST-ADVISORY-0001, CRITICAL, fixed in 0.0.1`' >"$answers/foreign"
  same "a CRITICAL fault is named also without a candidate" "1 no_candidate foreign_critical" "$(released)"
}
test_version() {
  reset
  jq --null-input --arg tag "v$version" '[{tag_name: $tag, draft: false}]' >"$answers/releases"
  same "a used version" "1 version_used" "$(released)"
  jq --null-input --arg tag "v$version" '[{tag_name: $tag, draft: true}]' >"$answers/releases"
  same "a draft is not published" 0 "$(released)"
  echo '[{"tag_name": "v10.0.0", "draft": false}]' >"$answers/releases"
  same "a published version is greater" "1 version_not_greater" "$(released)"
}
test_dry_run() {
  local before
  reset
  echo no_candidate >"$answers/candidate"
  echo 1 >"$answers/gates"
  before=$(git -C "$work/good" for-each-ref)
  same "a dry run before the first candidate" "0 gate_not_green no_candidate" "$(check "$image" --dry-run)"
  same "a dry run shows release.json with zeros" "$version $(digest 0) 0 0" \
    "$(jq --raw-output '[.version, .images[0].digest, .proof.candidateRun, .proof.fullRun] | join(" ")' "$work/release.json")"
  same "a dry run changes nothing" "$before$image" \
    "$(git -C "$work/good" for-each-ref)$(git -C "$work/good" rev-parse HEAD)$(git -C "$work/good" status --porcelain)"
  same "a dry run waits for nothing" "$image" "$(cat "$answers/merge-check.calls")"
  reset
  same "a dry run with a candidate" 0 "$(check "$image" --dry-run)"
}

find_fault() { # group, title of the case that must turn red, sed command
  local copy out code=0
  copy=$(mktemp -d "$work/planted.XXXX")
  sed "$3" "$script" >"$copy/release-check.sh"
  chmod +x "$copy/release-check.sh"
  if cmp -s "$copy/release-check.sh" "$script"; then
    echo "the sed command changed nothing"
    return
  fi
  out=$(SCRIPT=$copy/release-check.sh "$self" "$1" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $2" <<<"$out"; then echo found; else echo "not found, exit $code"; fi
}
plant() { fault_later "$2" find_fault "$@"; }

only=${1:-}
make_repository
for group in tag gates full_run ask images foreign version dry_run; do
  if [[ -z $only || $only == "$group" ]]; then "test_$group"; fi
done
if [[ -z ${SCRIPT:-} ]]; then
  plant tag "a tag outside master" 's/if ! grep -qxF "$commit"/if false \&\& ! grep -qxF "$commit"/'
  plant tag "a tag one commit after the release commit" 's/ || has_version "$commit^1"//'
  plant gates "a red gate" '/fault gate_not_green/d'
  plant gates "a build that still runs is waited for" 's/$code -eq 3 && $dry == no/$code -eq 9/'
  plant full_run "a full run with other digests" 's/elif (.images | digests) == .*/elif true then "good"/'
  plant full_run "a full run with a skipped area" '/elif (.areas/d'
  plant full_run "a result of another attempt" 's/ or .attempt != $attempt//'
  plant full_run "a changed download" '/^    \[\[ sha256:/d'
  plant ask "only the full run: missing" 's/^  exit "$red"$/  exit 0/'
  plant ask "only the full run: a build that still runs is not waited for" '/== --full-run ]]; then$/,/^fi/s/dry=yes/dry=no/'
  plant images "an image that does not exist" '/fault digest_missing/s/fault/echo/'
  plant images "a finding of today" '/fault finding_blocks/s/fault finding_blocks/true/'
  plant images "a missing parts list" 's/ || $(unzip -Z1 .*; then$/ ]]; then/'
  plant foreign "a CRITICAL fault in an image of another maker" '/fault foreign_critical/s/fault foreign_critical/true/'
  plant foreign "a HIGH fault in an image of another maker" "s/'^CRITICAL in '/' in '/"
  plant foreign "a scan of the images of other makers that did not run is no result" 's/\[\[ $code -le 1 \]\] || fail "the scan of the images of other makers did not run"/code=0/'
  plant foreign "only one of the four images was scanned" '/did not look at/s/|| fail .*/|| true/'
  plant foreign "a scan that looked at no image" '/did not look at/s/|| fail .*/|| true/'
  plant foreign "the scan of the images of other makers runs beside the gates" 's/^start_foreign$//; s/^check_gates$/start_foreign; wait "$foreign_scan"; check_gates/'
  plant foreign "the scan of the images of other makers runs beside the gates" 's/^start_foreign$//; s/^check_gates$/check_gates; start_foreign/'
  plant foreign "a line in another form is no result" '/in a form that nobody knows/s/fail .*/true/'
  plant foreign "a scan that wrote no list is no result" 's/ || fail "the scan of the images of other makers wrote no list"/ || return 0/'
  plant foreign "a bad exception for an image of another maker" '/fault foreign_exception_bad/s/fault foreign_exception_bad/true/'
  plant foreign "a CRITICAL fault that nobody has repaired stops nothing, and a person sees it" "/^    sed 's.^.look  /d"
  plant foreign "a bad exception for an image of another maker: a person sees which one" '/look  exception /d'
  plant foreign "a person sees for which image nobody looked at the program itself" 's/$3 == "-" {/$3 == "TEST" {/'
  plant version "a used version" '/fault version_used/s/fault version_used/true/'
  plant version "a draft is not published" 's/select(.draft == false) | //'
  plant dry_run "a dry run waits for nothing" 's/\[\[ $dry == yes \]\] || options=/options=/'
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
