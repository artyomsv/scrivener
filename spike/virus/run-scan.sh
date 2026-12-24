#!/usr/bin/env bash
# Run one mode of scan_trial.py in a new container with the settings of part 04, section 15.2.
#   run-scan.sh <image> <tar with pages> <volume with signatures> <mode> [engine]
set -euo pipefail

image=$1 pages=$2 volume=$3 mode=$4 engine=${5:-}
here=$(cd "$(dirname "$0")" && pwd)
name="spike2-virus-$mode$engine"
input=$(mktemp)
trap 'rm -f "$input"' EXIT

cp "$pages" "$input"
tar --append --file "$input" --directory "$here" scan_trial.py
tar --append --file "$input" --directory "$here/../ocr-image" trial.py
docker create -i --name "$name" \
  --user 10001:10001 --read-only \
  --memory 4g --memory-swap 4g --cpus 4 --pids-limit 512 \
  --tmpfs /work:rw,nosuid,nodev,noexec,size=1536m,mode=0700,uid=10001,gid=10001 \
  --tmpfs /tmp:rw,nosuid,nodev,noexec,size=256m,mode=0700,uid=10001,gid=10001 \
  --cap-drop ALL --security-opt no-new-privileges --ulimit core=0:0 \
  --restart no --ipc private --log-driver none --network none \
  --mount "type=volume,source=$volume,target=/signatures,readonly" \
  "$image" python -c 'import os,sys,tarfile
tarfile.open(fileobj=sys.stdin.buffer, mode="r|").extractall("/work/in", filter="data")
os.execvp("python", ["python", "/work/in/scan_trial.py", *sys.argv[1:]])' "$mode" "$engine" >/dev/null
# Its own planted faults: spike/ocr-image/run-locked.sh self-test
python3 "$here/../ocr-image/check_settings.py" "$name" | tail -1
status=0
docker start --attach --interactive "$name" <"$input" || status=$?
echo "exit code $status, killed for memory: $(docker inspect --format '{{.State.OOMKilled}}' "$name")"
docker rm "$name" >/dev/null
exit "$status"
