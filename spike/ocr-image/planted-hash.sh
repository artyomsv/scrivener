#!/usr/bin/env bash
# The whole image build must stop when one hash of models.lock is different.
set -euo pipefail
folder=$(mktemp -d)
cp ./* "$folder"
python3 - "$folder/models.lock" <<'P'
import re, sys
text = open(sys.argv[1]).read()
match = re.search(r'file = "docling-project--docling-layout-heron/model.safetensors".*?^sha256 = "(.)', text, re.S | re.M)
at = match.start(1)
open(sys.argv[1], "w").write(text[:at] + ("1" if text[at] == "0" else "0") + text[at + 1:])
P
diff models.lock "$folder/models.lock" || true
status=0
docker build --progress plain --target runtime --tag spike2-planted "$folder" >"$folder/log" 2>&1 || status=$?
grep -a "MODEL CHECK FAILED" "$folder/log" | sort -u | cut -c1-400 || true
if [ "$status" = 0 ] || docker image inspect spike2-planted >/dev/null 2>&1; then
  echo "the build did not stop"; exit 1
fi
grep -aq "wrong hash for docling-project--docling-layout-heron/model.safetensors" "$folder/log" \
  || { echo "the build stopped for another reason"; tail -30 "$folder/log"; exit 1; }
echo "the build stopped with exit code $status at the planted wrong hash, and there is no image"
