#!/usr/bin/env bash
# T-OPS-20: tests the job "signatures" of deploy/local/compose.yml, which loads the virus signatures (part 09,
# section 14.4). Needs Linux with Docker, bash, git and jq. Not as root.
#
#   ci/test-signatures.sh                      without the internet: the cases of ci/signatures-in-container.sh and
#                                              the settings of the job, then planted faults in all its files
#   ci/test-signatures.sh internet <folder>    only for the full run: the job asks the real servers once. The
#                                              folder keeps the files for the next night, so that only new
#                                              files are loaded. It is made when it is missing
# shellcheck disable=SC2016 # Texts for the shell in the container and for the sed commands of the faults.
set -euo pipefail

what=${1:-cases}
if ! [[ ($# -le 1 && $what == cases) || ($# -eq 2 && $what == internet) ]]; then
  echo "usage: $0 [internet <folder>]" >&2
  exit 2
fi

root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
image=$(awk '$1 == "clamav" { print $3 }' "$root/deploy/images.lock")
walls=(--rm --read-only --cap-drop ALL --security-opt no-new-privileges --user "$(id -u):$(id -g)")
cases=0
red=0
export COMPOSE_PROJECT_NAME=docvault-signatures
export COMPOSE_FILE=$work/deploy/local/compose.yml:$work/test.yml

clean_up() {
  docker compose --profile sandbox down --volumes >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT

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
. "$root/ci/planted-faults.sh"

# Docker sends the results and the errors of a tool on two ways. In one file, half an error can stand before
# "FAIL" in the same line. So the caller writes the errors to their own place.
inner_cases() { # folder with the files of the job, file with the cases if it is not the real one
  # The small programs stand in /tmp, and Docker forbids programs in a tmpfs without the word "exec".
  docker run "${walls[@]}" --network none --tmpfs /tmp:size=64m,mode=1777,exec --tmpfs /var/tmp:size=64m,mode=1777 \
    --volume "$1:/docvault/signatures:ro" --volume "${2:-$root/ci/signatures-in-container.sh}:/cases.sh:ro" \
    --entrypoint timeout "$image" --kill-after 5 180 bash /cases.sh /docvault/signatures/signatures.sh
}

compose_files() {
  git -C "$root" archive HEAD deploy | tar -x -C "$work"
  # Compose wants each name of .env. The user is the one of this test.
  sed 's/=.*/=1/' "$work/deploy/local/.env.example" >"$work/deploy/local/.env"
  sed -i "s/^DOCVAULT_UID=.*/DOCVAULT_UID=$(id -u)/; s/^DOCVAULT_GID=.*/DOCVAULT_GID=$(id -g)/" "$work/deploy/local/.env"
  # No other thing on this machine may have the name of the real volume.
  printf 'volumes:\n  clam-signatures: { name: docvault-signatures-test }\n' >"$work/test.yml"
  if [[ $what == cases ]]; then printf 'networks:\n  edge: { internal: true }\n' >>"$work/test.yml"; fi
}

# The settings in one text. A fault in compose.yml must change it.
settings() { # compose file
  docker compose --file "$1" --env-file "$work/deploy/local/.env" --profile sandbox config --format json |
    jq --raw-output '. as $all | .services.signatures
      | "image \(.image)", "root read-only \(.read_only)", "rights \(.cap_drop | tojson) \(.security_opt | tojson) core \(.ulimits.core | tojson)",
        "user \(.user)", "networks \(.networks | keys | join(" "))", "ports \(.ports // [] | length)", "secrets \(.secrets // [] | length)",
        "environment \(.environment // {} | length)", "privileged \(.privileged // false)",
        "mounts \([.volumes[] | "\(.type):\(.target):\(.read_only // false)"] | sort | join(" "))",
        "profiles \(.profiles // [] | join(" "))", "volume \($all.volumes["clam-signatures"].name)",
        "can write into the volume: \([$all.services | to_entries[] | select(any(.value.volumes[]?; .source == "clam-signatures" and .read_only != true)) | .key] | join(" "))"'
}

good_settings() {
  cat <<TEXT
image $image
root read-only true
rights ["ALL"] ["no-new-privileges:true"] core 1
user $(id -u):$(id -g)
networks edge
ports 0
secrets 0
environment 0
privileged false
mounts bind:/docvault/signatures:true volume:/var/tmp:false
profiles sandbox
volume clam-signatures
can write into the volume: signatures
TEXT
}

# The only addresses of the job, and whole files of the makers
addresses() { # freshclam.conf
  grep -E '^(DatabaseMirror|PrivateMirror|DatabaseCustomURL|DNSDatabaseInfo|HTTPProxy|ScriptedUpdates|MaxAttempts|ExtraDatabase)' "$1" | LC_ALL=C sort | paste -sd ,
}
good_addresses="DNSDatabaseInfo current.cvd.clamav.net,DatabaseMirror https://database.clamav.net,MaxAttempts 1,ScriptedUpdates no"

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, sed command for signatures.sh

find_fault() { # as for "plant", and a file with cases if it is not the real one
  local copy
  copy=$(mktemp -d "$work/copy.XXXXXX")
  cp "$root"/deploy/signatures/* "$copy"
  sed -i "$2" "$copy/signatures.sh"
  chmod -R a+rX "$copy"
  if cmp -s "$copy/signatures.sh" "$root/deploy/signatures/signatures.sh"; then
    echo "the sed command changed nothing"
    return
  fi
  inner_cases "$copy" "${3:-}" >"$copy/output" 2>"$copy/errors" || true
  if grep -qxF "FAIL $1" "$copy/output"; then echo found; else cat "$copy/output" "$copy/errors"; fi
}

# Half a line of a tool stands in the errors when the case turns red. The second gives it time to arrive.
plant_error() {
  local noisy=$work/noisy.sh title="an error of a tool in the same moment hides no red case"
  sed 's/^    red=$((red + 1))$/&\n    printf "TEST-error without an end" >\&2\n    sleep 1/' "$root/ci/signatures-in-container.sh" >"$noisy"
  if cmp -s "$noisy" "$root/ci/signatures-in-container.sh"; then
    same "planted fault: $title" found "the sed command changed nothing"
    return
  fi
  fault_later "$title" find_fault "the set before stays" '/then link previous/d' "$noisy"
}

# The old way to join the lines of an output. It ends at a single quote.
plant_quote() {
  local old=$work/old-join.sh title="a single quote in an output is only a sign"
  sed 's/ | in_one_line$/ | xargs/' "$root/ci/signatures-in-container.sh" >"$old"
  if cmp -s "$old" "$root/ci/signatures-in-container.sh"; then
    same "planted fault: $title" found "the sed command changed nothing"
    return
  fi
  # The job itself has no fault here, only one more comment.
  fault_later "$title" find_fault "$title" '$a # TEST' "$old"
}

plant_setting() { # title, sed command for compose.yml
  local copy=$work/deploy/local/fault.yml text result=found
  sed "$2" "$work/deploy/local/compose.yml" >"$copy"
  text=$(settings "$copy") || result="Compose cannot read the file"
  if [[ $text == "$(good_settings)" ]]; then result="not found"; fi
  same "planted fault: $1" found "$result"
}

test_offline() {
  local output count
  output=$(inner_cases "$root/deploy/signatures" 2>"$work/errors") || true
  printf '%s\n' "$output"
  cat "$work/errors"
  count=$(sed -nE '$s/^([1-9][0-9]*) cases, 0 red$/\1/p' <<<"$output")
  same "all cases in the container are green" yes "$([[ -n $count ]] && echo yes || echo no)"
  cases=$((cases + ${count:-0}))

  same "the settings of the job" "$(good_settings)" "$(settings "$work/deploy/local/compose.yml")"
  same "the job has fixed addresses and loads whole files" "$good_addresses" "$(addresses "$root/deploy/signatures/freshclam.conf")"
  # With its real walls and the real freshclam, but without a way to the internet
  same "with its walls the job can write into a new volume, and a failed load is red" \
    "signatures.sh: ERROR load_failed code=11 signatures.sh: ERROR no_signatures exit 1" "$(job)"
}

test_faults() {
  local file=$work/freshclam.conf
  plant "a damaged daily.cvd is refused" "/grep -qx 'Verification/d; s/\(sigtool --info.*\) || fail.*/\1 || true/"
  plant "a file without a word of sigtool is refused" "/grep -qx 'Verification/d"
  plant "the real sigtool refuses a file without the signature of the makers" "/grep -qx 'Verification/d; s/\(sigtool --info.*\) || fail.*/\1 || true/"
  plant "a file without a date is refused" 's/|| fail "file_damaged $file"$/|| made=1/'
  plant "a file from the future is refused" '/date_wrong/d'
  plant "a file that is older than the one in use is refused" 's/((made >= old)) || .*/:/'
  plant "half a set is refused" 's/^    \[\[ -f $root.*/    [[ -e $root\/download\/$file ]] || continue/'
  plant "a link in the download folder is refused" 's/ && ! -L [^ ]* \]\]/ ]]/'
  plant "the old set stays when the load fails" '/load_failed/d'
  plant "the set is complete before the link moves" 's/^  copy_and_check$/  :/; s/^  link current .*/&\n  new=$root\/current\n  copy_and_check/; s/if same_as_current/if false/'
  plant "the old set is there until the link moves" 's/^  link current/  rm "$root\/current"\n&/'
  plant "the set before stays" '/then link previous/d'
  plant "two sets stay" 's/^      rm -rf "$folder"/      :/'
  plant "the date file has the date of daily.cvd" 's/^  made=.*daily.cvd")$/  made=$(date +%s)/'
  plant "a run that stopped before the date gets the right date" '/^    write_date/d'
  plant "a sandbox can read the set, but not the download folder" 's/ -m 700//'
  plant "the log says how old a set of 3 days is" 's/^warn_days=.*/warn_days=4/'
  plant "the log says how old a set of 6 days is" 's/^error_days=.*/error_days=7/'
  plant "the health check with a set of 6 days" 's/((days < error_days))/true/'
  plant "the log says it also when the load fails" '/^  trap ending EXIT/d'
  plant "what a stopped run left is deleted" '0,/^  clean$/{/^  clean$/d}'
  plant "two runs never work at the same time" '/flock/d'
  plant "a stop directly after the move of the link keeps the new set" 's/ && $(basename "$new") != .* \]\]; then/ ]]; then/'
  plant "a sandbox that holds each file it can read does not stop the job" 's/download\/lock/lock/'
  plant "a server that never ends is a fault, and the old set stays" 's/  timeout --kill-after=10 "$longest" freshclam/  freshclam/'
  plant "a new start of the container does not ask again" 's/then echo $((now + day)).*/then rm "$root\/next"; fi/'
  plant "after a fault a new start does not ask again" '/^    echo $((now + retry))/d'
  plant "a changed clock does not stop the job" 's/ && pause <= day//'
  plant "after a fault the job waits four hours" 's/^retry=[0-9]*/retry=60/'
  plant "the output has no message of a tool" 's/ >\/dev\/null 2>&1 9>&-//'
  plant_error
  plant_quote
  fault_results

  plant_setting "a port on the host" 's/^  signatures:$/&\n    ports: ["127.0.0.1::80"]/'
  plant_setting "a second network" 's/^    networks: \[edge\]$/    networks: [edge, data]/'
  plant_setting "a second volume" 's/^      - clam-signatures:\/var\/tmp$/&\n      - s3-data:\/other/'
  plant_setting "a secret" 's/^  signatures:$/&\n    secrets: [db_app]/'
  plant_setting "files of the job that it can change" 's/^\(      - ..\/signatures:.*\):ro$/\1/'
  plant_setting "a root file system that it can change" 's/^  read_only: true/  read_only: false/'
  plant_setting "another service that can write into the volume" 's/^      - s3-data:\/var\/tmp$/&\n      - clam-signatures:\/other/'
  plant_setting "a start without the profile" '/^    profiles: \[sandbox\]$/d'
  sed 's/database.clamav.net/mirror.invalid/' "$root/deploy/signatures/freshclam.conf" >"$file"
  same "planted fault: another address" found "$([[ $(addresses "$file") == "$good_addresses" ]] && echo "not found" || echo found)"
}

job() { # Prints the lines of the job and its exit code
  local code=0
  docker compose run --rm -T signatures once >"$work/output" 2>&1 </dev/null || code=$?
  echo "$(grep '^signatures.sh' "$work/output" | xargs) exit $code"
}

in_volume() { # commands. The folder of the test is /keep
  docker run "${walls[@]}" --network none --tmpfs /tmp:size=1g,mode=1777 --volume docvault-signatures-test:/var/tmp \
    --volume "$keep:/keep" --entrypoint bash "$image" -euc "$1"
}

# One question to the real servers. The planted faults are in copies of the real files.
test_internet() {
  local first
  docker volume create docvault-signatures-test >/dev/null
  in_volume 'mkdir -m 700 /var/tmp/download; cp /keep/* /var/tmp/download/ 2>/dev/null || echo "no files of the last night"'
  first=$(job)
  echo "the job says: $first"
  same "the job loads a real set" yes "$([[ $first =~ ^signatures.sh:\ new_set\ date=[0-9TZ:-]+\ exit\ 0$ ]] && echo yes || echo no)"
  in_volume 'rm -f /keep/*; cp /var/tmp/download/{main,daily,bytecode}.cvd /var/tmp/download/freshclam.dat /keep/'
  same "the health check is green" 0 "$(docker compose run --rm -T signatures check >/dev/null 2>&1 </dev/null && echo 0 || echo $?)"
  in_volume 'ls -lL /var/tmp/current/; cat /var/tmp/signatures-at'
  # The marker of the test files for virus scanners, in two parts, so this file is no finding itself.
  same "the set finds the test marker and says a clean file is clean" "clean: OK marker: found" "$(in_volume '
    printf "%s%s" "X5O!P%@AP[4\\PZX54(P^)7CC)7}\$EICAR-STANDARD-" "ANTIVIRUS-TEST-FILE!\$H+H*" >/tmp/marker
    echo TEST-clean >/tmp/clean
    clamscan --database=/var/tmp/current/ --no-summary --fail-if-cvd-older-than=7 /tmp/clean /tmp/marker >/tmp/answer 2>&1 || true
    echo "clean: $(sed -n "s|^/tmp/clean: ||p" /tmp/answer) marker: $(grep -q "^/tmp/marker: .* FOUND$" /tmp/answer && echo found || echo no)"')"
  # Same length, so only the hash and the signature can tell the difference.
  same "the real sigtool finds each planted fault" "good:0 bit:1 date:1" "$(in_volume '
    try() { sigtool --info "/tmp/$1.cvd" 2>/dev/null | grep -qx "Verification OK\." && echo -n "$1:0 " || echo -n "$1:1 "; }
    cp /var/tmp/current/bytecode.cvd /tmp/good.cvd
    cp /tmp/good.cvd /tmp/bit.cvd
    old=$(head -c 5001 /tmp/good.cvd | tail -c 1 | od -An -tu1)
    printf "\\x$(printf %x $((old ^ 1)))" | dd of=/tmp/bit.cvd bs=1 seek=5000 conv=notrunc status=none
    made=$(head -c 512 /tmp/good.cvd | cut -d : -f 9 | tr -d " ")
    { head -c 512 /tmp/good.cvd | sed "s/:$made/:$((made + 1))/"; tail -c +513 /tmp/good.cvd; } >/tmp/date.cvd
    [[ $(stat -c %s /tmp/date.cvd) == "$(stat -c %s /tmp/good.cvd)" ]] || echo -n "other length "
    try good; try bit; try date' | xargs)"
}

"$root/ci/foreign-images.sh" clamav
compose_files
if [[ $what == internet ]]; then
  mkdir -p "$2"
  keep=$(cd "$2" && pwd)
  test_internet
else
  test_offline
  if [[ $red -eq 0 ]]; then test_faults; fi
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
