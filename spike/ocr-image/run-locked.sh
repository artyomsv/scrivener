#!/usr/bin/env bash
# Start the trial image with the settings of part 04, section 15.2, read them back, and run trial.py in it.
#   run-locked.sh <image> <tar with pages> locked      the exact settings
#   run-locked.sh <image> <tar with pages> open-root   the same, but the root is writable: "docker diff"
#                                                      then lists each path that a tool wants to write
#   run-locked.sh <image> <tar with pages> self-test   the check of the settings must see 6 planted faults
set -euo pipefail

image=$1 pages=$2 mode=$3
here=$(cd "$(dirname "$0")" && pwd)
name="spike2-$mode"

settings=(
  --user 10001:10001 --read-only
  --memory 4g --memory-swap 4g --cpus 4 --pids-limit 512
  --tmpfs /work:rw,nosuid,nodev,noexec,size=1536m,mode=0700,uid=10001,gid=10001
  --tmpfs /tmp:rw,nosuid,nodev,noexec,size=256m,mode=0700,uid=10001,gid=10001
  --cap-drop ALL --security-opt no-new-privileges --ulimit core=0:0
  --restart no --ipc private --log-driver none
  --mount type=volume,source=spike2-signatures,target=/signatures,readonly
)

make_container() { # name, more settings
  local container=$1; shift
  docker rm -f "$container" >/dev/null 2>&1 || true
  docker create -i --name "$container" "${settings[@]}" --network "${NETWORK:-none}" "$@" "$image" \
    python -c 'import os,sys,tarfile
tarfile.open(fileobj=sys.stdin.buffer, mode="r|").extractall("/work/in", filter="data")
os.execvp("python", ["python", "/work/in/trial.py", "all"])' >/dev/null
}

if [ "$mode" = self-test ]; then
  make_container "$name"
  python3 "$here/check_settings.py" "$name"
  planted=("--cap-add NET_RAW" "--memory-swap 5g" "--read-only=false" "--pids-limit 1024" "--tmpfs /tmp:rw,size=256m")
  for fault in "${planted[@]}"; do
    # shellcheck disable=SC2086  # the fault is an option and its value
    make_container "$name" $fault
    if python3 "$here/check_settings.py" "$name" >/dev/null; then
      echo "the check did not see: $fault"; exit 1
    fi
    echo "planted fault was found: $fault"
  done
  NETWORK=bridge make_container "$name"
  if python3 "$here/check_settings.py" "$name" >/dev/null; then echo "the check did not see a network"; exit 1; fi
  echo "planted fault was found: a network"
  docker rm "$name" >/dev/null
  exit 0
fi

input=$(mktemp)
cp "$pages" "$input"
tar --append --file "$input" --directory "$here" trial.py
status=0
if [ "$mode" = locked ]; then
  make_container "$name" --env TRIAL_LOCKED=yes
  python3 "$here/check_settings.py" "$name"
else
  make_container "$name" --env TRIAL_LOCKED=no --read-only=false
fi
docker start --attach --interactive "$name" <"$input" || status=$?
echo "exit code $status, killed for memory: $(docker inspect --format '{{.State.OOMKilled}}' "$name")"
echo "paths changed outside of the memory folders (docker diff):"
docker diff "$name" | sed 's/^/  /' | head -60
docker rm "$name" >/dev/null
exit "$status"
