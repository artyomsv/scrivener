#!/usr/bin/env bash
# Facts about the image and checks of its content. Each check must first find a planted fault.
set -euo pipefail
image=$1
root() { docker run --rm -i --network none --user 0:0 --env HOME=/tmp --env TMPDIR=/tmp "$@"; }

echo "== size and versions"
docker image inspect --format 'size {{.Size}} bytes, id {{.Id}}' "$image"
docker history --format '{{.Size}}\t{{.CreatedBy}}' "$image" | cut -c1-150
root "$image" sh -c 'python -VV; tesseract --version | head -2; clamscan --version; du -sm /opt/venv /models /usr; locale -a'
root "$image" python - <<'P'
import importlib.metadata as m
rows = []
for d in m.distributions():
    x = d.metadata
    licence = x.get("License-Expression") or "; ".join(c.split(" :: ")[-1] for c in x.get_all("Classifier") or [] if c.startswith("License")) or (x.get("License") or "none named").split("\n")[0][:60]
    rows.append(f"{d.name}=={d.version}  {licence}")
print("\n".join(sorted(rows, key=str.lower)))
print(len(rows), "python packages")
P
root "$image" sh -c "dpkg-query -W -f '\${Package}=\${Version}\n' | tr '\n' ' '"; echo

echo "== forbidden tools (part 04, section 20.1)"
tools='found=0; for t in curl wget git gcc cc g++ make freshclam clamd; do p=$(command -v $t) && { echo "found $p"; found=1; }; done
for d in /var/lib/clamav /var/lib/apt/lists /var/cache/apt/archives /root/.cache; do f=$(find $d -type f ! -name lock 2>/dev/null | head -3); [ -z "$f" ] || { echo "found $f"; found=1; }; done; exit $found'
if root "$image" sh -c "printf '#!/bin/sh\n' >/usr/bin/wget; chmod +x /usr/bin/wget; $tools"; then echo "planted tool was not found"; exit 1; fi
root "$image" sh -c "$tools"
echo "none"

echo "== model files"
models() { docker run --rm -i --network none --user 0:0 --volume "$PWD/models.py:/check/models.py:ro" "$image" sh -c "$1"; }
models 'python /check/models.py check /models/models.lock /models'
models 'python /check/models.py strays /models /'
for fault in \
  'echo x >/opt/venv/lib/TEST-planted.pth; python /check/models.py strays /models /' \
  'echo x >/opt/venv/TEST-planted.onnx; python /check/models.py strays /models /' \
  'echo x >/models/TEST-planted; python /check/models.py check /models/models.lock /models' \
  'sed -i "0,/^licence = .*/s///" /models/models.lock; python /check/models.py check /models/models.lock /models'; do
  if models "$fault"; then echo "planted fault was not found"; exit 1; fi
done
# Each hash alone: change its first character and expect the message with the name of this file.
docker run --rm -i --network none --user 0:0 --volume "$PWD/models.py:/check/models.py:ro" "$image" python - <<'P'
import re, subprocess, sys
text = open("/models/models.lock").read()
names = re.findall(r'^file = "(.+)"', text, re.M)
hashes = list(re.finditer(r'^sha256 = "(.)', text, re.M))
assert len(names) == len(hashes) > 0
for name, match in zip(names, hashes):
    at = match.start(1)
    open("/tmp/planted.lock", "w").write(text[:at] + ("1" if text[at] == "0" else "0") + text[at + 1:])
    run = subprocess.run([sys.executable, "/check/models.py", "check", "/tmp/planted.lock", "/models"], capture_output=True, text=True)
    assert run.returncode == 1 and f"wrong hash for {name}:" in run.stderr, (name, run)
print("a wrong hash was found for each of", len(names), "files")
P
