#!/usr/bin/env bash
# Tests ci/report-guard.sh and ci/report-upload.sh with made report folders. All planted values are made here at run time.
# First all cases must pass. Then each planted fault in a copy of the script must turn the named case
# red. The planted faults run at the same time.
# ci/test-browser-frame.sh runs the script on real traces. Needs zip and unzip.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$name".
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
guard=${GUARD:-$(dirname "$self")/report-guard.sh}
upload=${UPLOAD:-$(dirname "$self")/report-upload.sh}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
report=$work/report
stack=$work/secrets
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

random() { od -An -v -N32 -tx1 /dev/urandom | tr -d ' \n'; }
secret=$(random)
key_line=$(random)
one_time=$(printf '%06d' $(($(od -An -v -N4 -tu4 /dev/urandom) % 1000000)))
host=host-$(random | head -c 12).invalid
hash=$(printf TEST | sha1sum | cut -d' ' -f1)

put() { # path, content
  mkdir -p "$(dirname "$1")"
  printf '%s\n' "$2" >"$1"
}

fresh() { # a good report folder, and the files of one trace in $work/trace
  rm -rf "$report" "$work/trace"
  put "$report/.last-run.json" '{"status":"failed"}'
  put "$report/TEST-run/.last-run.json" '{"status":"passed"}'
  put "$report/TEST-case/error-context.md" "TEST https://app.localhost:8443/test"
  put "$report/TEST-case/test-failed-1.png" TEST
  put "$work/trace/trace.trace" '{"url":"https://id.localhost:8444/?to=https%3A%2F%2Fapp.localhost%3A8443"}'
  put "$work/trace/trace.network" '{"url":"wss://app.localhost:8443/test"}'
  put "$work/trace/trace.stacks" '{}'
  put "$work/trace/resources/$hash.html" '<svg xmlns="http://www.w3.org/2000/svg"></svg>'
  put "$work/trace/src/$hash.ts" 'const test = `https://${name}`;'
  put "$work/trace/attachments/$hash" TEST
  put "$work/trace/screencast/page@TEST.jpeg" TEST
}

repeat() { # text, number
  local i
  for ((i = 0; i < $2; i++)); do printf '%s' "$1"; done
}

# The start of a PNG, a text part and then packed bytes. No program opens it.
png() { # packed bytes, text
  printf '\x89PNG\r\n\x1a\n\0\0\0\x0dtEXtTEST\0%s\0\0\0\0\x20IDAT\x01%s\xff' "${2:-TEST}" "$1" \
    >"$report/TEST-case/test-failed-1.png"
}

pack() { # packs $work/trace into the report
  rm -f "$report/TEST-case/trace.zip"
  (cd "$work/trace" && zip -q -r -D "$report/TEST-case/trace.zip" .)
}

check() { # title, exit code, text that the log must have
  local code=0 log
  log=$("$guard" "$report" "$stack" 2>&1) || code=$?
  if [[ $log != *"$3"* ]]; then
    same "$1" "a log with: $3" "exit $code, $log"
  elif [[ $log == *"$secret"* || $log == *"$key_line"* || $log == *"$one_time"* || $log == *"$host"* ]]; then
    same "$1" "a log without the value" "the value is in the log"
  else
    same "$1" "exit $2" "exit $code"
  fi
}

test_secrets() {
  fresh
  put "$report/TEST-case/error-context.md" "TEST $secret TEST"
  check "a secret in a file" 1 "FOUND TEST-case/error-context.md: a secret of the stack"
  fresh
  put "$report/TEST-run/.last-run.json" "{\"TEST\":\"$secret\"}"
  check "a secret in the result file of a folder" 1 "FOUND TEST-run/.last-run.json: a secret of the stack"
  fresh
  put "$work/trace/resources/$hash.json" "{\"test\":\"$secret\"}"
  pack
  check "a secret inside a trace" 1 "FOUND TEST-case/trace.zip:resources/$hash.json: a secret of the stack"
  fresh
  put "$work/trace/trace.trace" "{\"value\":\"-----BEGIN TEST-----\\n$key_line\\n\"}"
  pack
  check "a line of a key inside a trace" 1 "trace.zip:trace.trace: a secret of the stack"
  fresh
  put "$report/$secret.md" TEST
  check "a secret in the name of a file" 1 "FOUND (a name with a secret): a secret of the stack in the name"
  fresh
  put "$report/TEST-case/error-context.md" "- textbox \"TEST\": \"$one_time\""
  check "a one-time code in the text of a page" 1 "FOUND TEST-case/error-context.md: a one-time code"
  fresh
  put "$report/TEST-case/error-context.md" "TEST 1${one_time}1"
  check "the digits of a one-time code in a longer number" 0 "0 findings"
  # The secret of this code counts from 0, so nobody can use it.
  fresh
  put "$work/trace/trace.trace" '{"value":"000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM"}'
  pack
  check "a vault code inside a trace" 1 "trace.zip:trace.trace: a vault code or a recovery key"
  fresh
  put "$work/trace/trace.trace" '{"value":"000G-40\u001b[7mR4-0M30-E209-185G\u001b[27m-R38E-1W81-24GK-FVAM"}'
  pack
  check "a vault code with a colour inside" 1 "trace.zip:trace.trace: a vault code or a recovery key"
  fresh
  put "$report/TEST-case/error-context.md" "- paragraph: $(tr -d - <<<"000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM")"
  check "the sheet of a vault code" 1 "error-context.md: a vault code or a recovery key"
  fresh
  put "$report/TEST-case/error-context.md" "- paragraph: 000G40R40M30E209185GR38E1W8124GK
- paragraph: \"Check group: PKBN\""
  check "the sheet of a recovery key" 1 "error-context.md: a vault code or a recovery key"
  fresh
  local sheet
  sheet=$(tr - ' ' <<<"000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN")
  put "$report/TEST-case/error-context.md" "${sheet/E209 /E209$'\n'  }"
  check "a sheet in two lines" 1 "error-context.md: a vault code or a recovery key"
  fresh
  put "$work/trace/trace.trace" "{\"value\":\"${sheet/E209 /E209\\n}\"}"
  pack
  check "a sheet in two lines of JSON" 1 "trace.zip:trace.trace: a vault code or a recovery key"
  fresh
  # Two groups of this ID have 8 different signs. Else a search for two groups would count them as too equal.
  put "$report/TEST-case/error-context.md" "TEST 00001234-5678-4000-8000-000000000001 TEST"
  check "an ID is no vault code" 0 "0 findings"
  fresh
  put "$work/trace/resources/$hash.js" 'const ALL = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";'
  pack
  check "the row of all characters is no vault code" 0 "0 findings"
  fresh
  png "$(repeat D 32) $(repeat VJ 16) Y$(repeat X 31)"
  check "the packed bytes of a picture with one colour are no vault code" 0 "0 findings"
  fresh
  png "$(repeat ABCDEFG 4)ABCD"
  check "7 different signs are no vault code" 0 "0 findings"
  fresh
  png "$(repeat ABCDEFGH 4)"
  check "8 different signs are a vault code" 1 "test-failed-1.png: a vault code or a recovery key"
  fresh
  png "$(repeat D 32)" "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM"
  check "a vault code in a text of a picture" 1 "test-failed-1.png: a vault code or a recovery key"
  same "a find does not show the code" 0 "$("$guard" "$report" "$stack" 2>&1 | grep -c 000G || true)"
}

test_addresses() {
  fresh
  put "$work/trace/trace.network" "{\"url\":\"https://$host/test\"}"
  pack
  check "a foreign address inside a trace" 1 "trace.zip:trace.network: an address that is not *.localhost"
  fresh
  put "$report/TEST-case/error-context.md" "https://app.localhost:8443/?to=https%3A%2F%2F$host"
  check "a foreign address in a query" 1 "error-context.md: an address"
  fresh
  put "$report/TEST-case/error-context.md" "{\"url\":\"https:\\/\\/$host\"}"
  check "a foreign address in JSON" 1 "error-context.md: an address"
  fresh
  put "$report/TEST-case/error-context.md" "https://app.localhost.$host/"
  check "an address that only starts like a good one" 1 "error-context.md: an address"
  fresh
  put "$report/TEST-case/error-context.md" "https://app.localhost:8443@$host/"
  check "a good name before the foreign one" 1 "error-context.md: an address"
}

test_files() {
  fresh
  put "$report/TEST-case/video.webm" TEST
  check "a wrong file type" 1 "FOUND TEST-case/video.webm: file type is not permitted"
  fresh
  put "$work/trace/resources/$hash.pdf" TEST
  pack
  check "a wrong file type inside a trace" 1 "$hash.pdf: file type is not permitted"
  fresh
  ln -s "$stack/TEST-value" "$report/TEST-case/TEST-link.md"
  check "a link" 1 "TEST-link.md: no normal file"
  fresh
  truncate -s 80000001 "$report/TEST-case/test-failed-1.png"
  check "a folder over the limit" 1 "the limit is 80000000"
  fresh
  truncate -s 200000001 "$work/trace/resources/$hash.bin"
  pack
  check "a small ZIP file with too much content" 1 "trace.zip: the unpacked files are over the limit"
}

test_zip() {
  fresh
  put "$work/trace/attachments/$hash" "$secret"
  pack
  rm -rf "$work/trace"
  mkdir -p "$work/trace/resources"
  mv "$report/TEST-case/trace.zip" "$work/trace/resources/$hash.bin"
  pack
  check "a secret in a ZIP file with another name, inside a trace" 1 \
    "trace.zip:resources/$hash.bin:attachments/$hash: a secret of the stack"
  fresh
  put "$report/TEST-case/trace.zip" TEST
  check "a broken ZIP file" 1 "trace.zip: this ZIP file cannot be read"
  fresh
  (cd "$work/trace" && zip -q -r -D -P TEST-other "$report/TEST-case/trace.zip" .)
  check "a ZIP file with a password" 1 "trace.zip: this ZIP file cannot be read"
}

test_no_check() {
  rm -rf "$report"
  check "no report folder" 2 "there is no report folder"
  mkdir "$report"
  check "an empty report folder" 2 "the report folder is empty"
  fresh
  put "$stack/TEST-short" TEST
  check "a secret that is too short to search" 2 "has no value"
  rm "$stack/TEST-short"
  mv "$stack" "$work/away"
  check "no secrets folder" 2 "there is no secrets folder"
  mkdir "$stack"
  check "an empty secrets folder" 2 "the secrets folder is empty"
  rmdir "$stack"
  mv "$work/away" "$stack"
}

# The guard of these cases has a limit of 5000 bytes, so that no case needs a big file.
ask_upload() { # title, "yes" or nothing for the upload, text that the summary must have, list of the pictures
  local out code=0
  : >"$work/output"
  : >"$work/summary"
  out=$(GITHUB_OUTPUT=$work/output GITHUB_STEP_SUMMARY=$work/summary "$work/small/report-upload.sh" TEST-what "$report" "$stack" "${@:4}" 2>&1) ||
    code=$?
  echo "$out" >"$work/log"
  if [[ $(<"$work/summary") == *"$3"* ]]; then
    same "$1" "exit 0 ${2:+upload=yes}" "exit $code $(<"$work/output")"
  else
    same "$1" "a summary with: $3" "$(<"$work/summary"), exit $code, $out"
  fi
}

# The rules of the list itself are in ci/test-picture-list.sh.
test_equal() {
  local list=$work/list picture
  fresh
  mkdir "$report/pictures"
  for picture in p01-TEST p02-TEST; do truncate -s 3000 "$report/pictures/${picture,,}.png"; done
  GITHUB_RUN_ID=1 "$work/small/picture-list.sh" write "$report/pictures" "$list" >"$work/written"
  echo TEST >>"$report/pictures/p02-test.png"
  ask_upload "equal pictures do not count for the size" yes "may be uploaded. 1 of 2 pictures belong" "$list"
  same "only the page that differs and the picture of the red test stay" "p02-test.png test-failed-1.png" \
    "$(find "$report" -name '*.png' -printf '%f\n' | sort | xargs)"
  ask_upload "no list of the pictures" yes "may be uploaded. No picture is left out: there is no list of master." "$work/no-list"
  same "without a list the picture stays" yes "$([[ -f $report/pictures/p02-test.png ]] && echo yes)"
  # It deleted one picture and then stopped.
  fresh
  mkdir "$report/pictures"
  truncate -s 3000 "$report/pictures/p01-test.png" "$report/pictures/p02-test.png"
  mv "$work/small/picture-list.sh" "$work/small/picture-list.good"
  printf '#!/bin/sh\nrm "$2/p01-test.png"\nexit 2\n' >"$work/small/picture-list.sh"
  chmod +x "$work/small/picture-list.sh"
  ask_upload "a list script that stops does not stop the upload" yes \
    "may be uploaded. The comparison with the pictures on master stopped, so some can be missing." "$list"
  same "the picture of the red test stays also then" "p02-test.png test-failed-1.png" \
    "$(find "$report" -name '*.png' -printf '%f\n' | sort | xargs)"
  mv "$work/small/picture-list.good" "$work/small/picture-list.sh"
  rm -rf "$report"
  put "$report/.last-run.json" '{"status":"passed"}'
  mkdir "$report/pictures"
  truncate -s 3000 "$report/pictures/p01-test.png" "$report/pictures/p02-test.png"
  ask_upload "a green run with only equal pictures" "" "TEST-what: nothing to upload. 2 of 2 pictures belong" "$list"
  same "this is no warning" "" "$(grep -F '::warning' "$work/log" || true)"
  rm -rf "$report"
  put "$report/.last-run.json" '{"status":"passed"}'
  ask_upload "a run without its pictures names them" "" "there are only hidden files. 0 of 0 pictures" "$list"
  same "and it is a warning" 1 "$(grep -cF '::warning' "$work/log" || true)"
}

test_upload() {
  mkdir "$work/small"
  sed 's/^max_bytes=.*/max_bytes=5000/' "$guard" >"$work/small/report-guard.sh"
  cp "$upload" "$work/small/report-upload.sh"
  cp "$(dirname "$self")/picture-list.sh" "$work/small/"
  chmod +x "$work/small/"*
  fresh
  ask_upload "the summary has the size" yes "TEST-what: 0.0 of 0 MB, may be uploaded."
  fresh
  truncate -s 5001 "$report/TEST-case/test-failed-1.png"
  ask_upload "the summary says that the size is the reason" "" "No report was uploaded, reason: size."
  fresh
  mkdir -p "$report/pictures"
  truncate -s 5001 "$report/pictures/TEST.png"
  ask_upload "without the pictures the rest is uploaded" yes "may be uploaded. The pictures are left out"
  same "the pictures are gone and those of the red test are there" "test-failed-1.png" \
    "$(find "$report" -name '*.png' -printf '%f')"
  fresh
  mkdir "$report/pictures"
  truncate -s 5001 "$report/pictures/TEST.png" "$report/TEST-case/test-failed-1.png"
  ask_upload "a folder that is too big also without the pictures" "" "reason: size. The pictures are left out"
  rm -rf "$report"
  put "$report/.last-run.json" '{"status":"passed"}'
  mkdir "$report/pictures"
  truncate -s 5001 "$report/pictures/TEST.png"
  ask_upload "a green run that is too big has nothing for the upload" "" "reason: size, and only pictures were there."
  rm -rf "$report"
  put "$report/.last-run.json" '{"status":"passed"}'
  put "$report/.TEST/TEST.md" TEST
  ask_upload "a folder with only hidden files" "" "reason: there are only hidden files."
  fresh
  mkdir "$report/pictures"
  truncate -s 5001 "$report/pictures/TEST.png"
  mkdir "$work/bin"
  printf '#!/bin/sh\ncase "$*" in *pictures*) exit 1 ;; esac\nexec /bin/rm "$@"\n' >"$work/bin/rm"
  chmod +x "$work/bin/rm"
  PATH="$work/bin:$PATH" ask_upload "the pictures cannot be deleted" "" "reason: size, and the pictures cannot be deleted."
  fresh
  put "$report/TEST-case/error-context.md" "TEST $secret TEST"
  mkdir -p "$report/pictures"
  truncate -s 5001 "$report/pictures/TEST.png"
  ask_upload "a secret in a folder that is too big" "" "No report was uploaded, reason: a finding"
  same "a finding deletes nothing" 2 "$(find "$report" -name '*.png' -printf x | wc -c)"
  fresh
  put "$report/TEST-case/error-context.md" "TEST $secret TEST"
  ask_upload "a finding is not the size" "" "No report was uploaded, reason: a finding"
  test_equal
  rm -rf "$report"
  ask_upload "a check that did not run" "" "size not known. No report was uploaded, reason: the check did not run."
}

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, sed command, "upload" for this script

find_fault() { # as for "plant"
  local copy out code=0 script=$guard
  if [[ ${3:-} == upload ]]; then script=$upload; fi
  copy=$(mktemp "$work/copy.XXXXXX")
  sed "$2" "$script" >"$copy"
  chmod +x "$copy"
  if cmp -s "$copy" "$script"; then
    echo "the sed command changed nothing"
    return
  fi
  if [[ $script == "$upload" ]]; then
    out=$(UPLOAD=$copy "$self" 2>&1) || code=$?
  else
    out=$(GUARD=$copy "$self" 2>&1) || code=$?
  fi
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

put "$stack/TEST-value" "$secret
$one_time"
put "$stack/tls/TEST.key" "-----BEGIN TEST-----
$(random)
$key_line
-----END TEST-----"
fresh
pack
check "a good report" 0 "report-guard: 12 files checked, 0 findings"
test_secrets
test_addresses
test_files
test_zip
test_no_check
test_upload
if [[ -z ${GUARD:-}${UPLOAD:-} ]]; then
  plant "a good report" 's/|^http:.*w3.*react/|^https:\/\/react/'
  plant "a secret inside a trace" 's/^  check_folder "$folder" zip .*/  :/'
  plant "a line of a key inside a trace" 's/>>"$work\/secrets" ||/| head -n 1 &/'
  plant "a secret in the name of a file" 's/^  if has_secret <<<"$1".*//'
  plant "a one-time code in the text of a page" 's/has_code <"$file"/false/'
  plant "the digits of a one-time code in a longer number" 's/grep -aqwF/grep -aqF/'
  plant "a vault code inside a trace" 's/^  if has_unlock_code .*//'
  plant "a vault code with a colour inside" 's/^  count=$(sed -E .*/  count=$(cat |/'
  plant "the sheet of a recovery key" 's/|$sheet"/"/'
  plant "a sheet in two lines" 's/grep -zaoP/grep -aoP/'
  plant "a sheet in two lines of JSON" 's/|\\\\\[nrt\])/)/'
  plant "the row of all characters is no vault code" 's/(?!0123456789[A-Z]*)//'
  plant "the packed bytes of a picture with one colour are no vault code" 's/different >= 8/different >= 1/'
  plant "7 different signs are no vault code" 's/different >= 8/different >= 7/'
  plant "8 different signs are a vault code" 's/different >= 8/different >= 9/'
  plant "a secret in the result file of a folder" 's/^  if has_secret <"$file".*//'
  plant "a good report" 's/ | "report "\*\/.last-run.json//'
  plant "an ID is no vault code" 's/){8}/){1}/'
  plant "a foreign address in a query" 's/s\/%3a\/:\/gI; //'
  plant "a foreign address in JSON" "s/; s.*u002f.*/' |/"
  plant "an address that only starts like a good one" 's/localhost\$/localhost/'
  plant "a wrong file type" 's/|| found "$4" "file type.*/|| true/'
  plant "a link" 's/-L $file || ! -f $file/! -e $file/'
  plant "a folder over the limit" 's/^max_bytes=.*/max_bytes=90000000/'
  plant "a small ZIP file with too much content" 's/^max_unpacked=.*/max_unpacked=900000000/'
  plant "a secret in a ZIP file with another name, inside a trace" 's/== 504b0304 /== 504b0304 \&\& $3 == *.zip /'
  plant "an empty report folder" 's/^\[\[ $checked -gt 0 \]\].*//'
  plant "a secret that is too short to search" 's/^      fail "a file of.*/      true/'
  plant "the summary has the size" 's/^echo "report-guard: the folder has .*//'
  plant "the summary says that the size is the reason" 's/^    reason=size$/    reason="a finding"/' upload
  plant "without the pictures the rest is uploaded" 's/ && -d $2\/pictures / \&\& -z x /' upload
  plant "the pictures are gone and those of the red test are there" 's/^  if rm -rf "$2\/pictures"/  if rm -rf "$2\/"*\/*.png/' upload
  plant "a finding deletes nothing" 's/files checked, 1 findings/files checked/; s/checked\$/checked/' upload
  plant "a secret in a folder that is too big" 's/^if \[\[ -z $reason \]\]/if true/' upload
  plant "a check that did not run" 's/^    reason="the check did not run"/    reason=size/' upload
  plant "a folder that is too big also without the pictures" 's/^    ask "$2" "$3"$/    reason=""/' upload
  plant "a green run that is too big has nothing for the upload" 's/! has_file "$2"; then reason="size/false; then reason="size/' upload
  plant "a folder with only hidden files" "s/ -name '\\.\\*' -prune -o//" upload
  plant "the pictures cannot be deleted" 's/^  if rm -rf "$2.pictures"; then/  rm -rf "$2\/pictures"\n  if true; then/' upload
  plant "equal pictures do not count for the size" 's/^if \[\[ $# -eq 4/if [[ $# -eq 9/' upload
  plant "a list script that stops does not stop the upload" 's/^    note=" The comparison .*/    exit 1/' upload
  plant "the picture of the red test stays also then" 's/^    note=" The comparison .*/&; rm -r "$2\/TEST-case"/' upload
  plant "a green run with only equal pictures" 's/^  reason=equal$/  reason=TEST/' upload
  plant "this is no warning" 's/^  reason=""$/  reason="TEST"/' upload
  plant "a finding is not the size" 's/PIPESTATUS\[0\]/PIPESTATUS[1]/' upload
  plant "a check that did not run" '$s/$/; exit 1/' upload
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
