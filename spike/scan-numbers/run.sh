#!/usr/bin/env bash
# One run in a new container with the settings of part 04, section 15.2 (core dump limit 1, no network).
#   run.sh <image> <scans.pdf> <out folder> <name of the run> <engine> <dpi> <page|whole> [last page]
# PROGRAM=second.py runs the second OCR of the amounts; its input is text.pdf in place of scans.pdf.
set -euo pipefail
image=$1 pdf=$2 out=$3 name=$4; shift 4
program=${PROGRAM:-measure.py}
here=$(cd "$(dirname "$0")" && pwd)
container="scan-reader-$name"
settings=(
  --user 10001:10001 --read-only
  --memory 4g --memory-swap 4g --cpus 4 --pids-limit 512
  --tmpfs /work:rw,nosuid,nodev,noexec,size=1536m,mode=0700,uid=10001,gid=10001
  --tmpfs /tmp:rw,nosuid,nodev,noexec,size=256m,mode=0700,uid=10001,gid=10001
  --cap-drop ALL --security-opt no-new-privileges --ulimit core=1:1
  --restart no --ipc private --log-driver none --network none
)
mkdir -p "$out"
export MSYS_NO_PATHCONV=1
docker create -i --name "$container" "${settings[@]}" "$image" python -c 'import os,sys,tarfile
tarfile.open(fileobj=sys.stdin.buffer, mode="r|").extractall("/work/in", filter="data")
for folder in (os.environ["HOME"], os.environ["TMPDIR"]): os.makedirs(folder)
os.execvp("python", ["python", "/work/in/'"$program"'", *sys.argv[1:]])' "$@" >/dev/null
docker inspect --format '{{json .HostConfig}}' "$container" >"$out/$name.settings.json"
status=0
tar --create --directory "$(dirname "$pdf")" "$(basename "$pdf")" --directory "$here" measure.py second.py |
  docker start --attach --interactive "$container" >"$out/$name.jsonl" 2>"$out/$name.err" || status=$?
echo "$name exit $status killed $(docker inspect --format '{{.State.OOMKilled}}' "$container") $(tail -1 "$out/$name.jsonl" | cut -c1-600)" | tee -a "$out/runs.log"
docker rm "$container" >/dev/null
