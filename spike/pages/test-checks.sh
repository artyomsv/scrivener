#!/usr/bin/env bash
# Plants faults and demands that check_pages.py finds each one. Use: test-checks.sh <good folder> <work folder>
set -euo pipefail
good=${1:?} work=${2:?}

expect() { # <text of the fault>
  if output=$(python check_pages.py "$work" 2>&1); then
    echo "not found: $1" >&2; exit 1
  fi
  grep -qF "FAULT: $1" <<< "$output" || { echo "other fault than '$1': $output" >&2; exit 1; }
  echo "found: $1"
}
# Changes a file and writes the new hash into the manifest, so that only the check of the content can find it.
plant() { # <file> <python expression on the bytes b>
  rm -rf "$work"; cp -r "$good" "$work"
  python - "$work" "$1" "$2" <<'P'
import hashlib, json, pathlib, sys
root, name, change = pathlib.Path(sys.argv[1]), sys.argv[2], sys.argv[3]
path, manifest = root / name, root / "manifest.json"
old = path.read_bytes()
new = eval(change, {"b": old})
assert new != old, "nothing was planted"
path.write_bytes(new)
data = json.loads(manifest.read_text("utf-8"))
data["files"][name]["sha256"] = hashlib.sha256(new).hexdigest()
manifest.write_text(json.dumps(data), "utf-8")
P
}

rm -rf "$work"; cp -r "$good" "$work"
printf x >> "$work/scans/p001.jpg"
expect "other bytes: scans/p001.jpg"
plant truth/p001.txt 'b.replace(b"TEST PAPER", b"REAL PAPER", 1)'
expect "no TEST line: p001.txt"
plant truth/p002.txt 'b.replace(b"CHF 0.0", b"CHF 9.0", 1)'
expect "other amount: p002.txt"
plant truth/p001.txt 'b.replace(b"TEST-PAGE-0001", b"TEST-PAGE-001")'
expect "digits are missing: p001.txt"
plant truth/p001.txt 'b.replace("ü".encode(), b"u", 1)'
expect "text layer of page 1: sets/s200-mixed.pdf"
plant hostile/eicar.txt 'b[:-1]'
expect "eicar.txt"
rm -rf "$work"

python make_pages.py --sets 5 --out "$work" > /dev/null
cmp "$work/truth/p005.txt" "$good/truth/p005.txt"
cmp "$work/sets/s5-scan.pdf" "$good/sets/s5-scan.pdf"
echo "a small run gives the same pages as the full run"
rm -rf "$work"
python make_pages.py --sets 5 --seed 2 --marker CANARY-SPIKE2 --out "$work" > /dev/null
if cmp -s "$work/truth/p005.txt" "$good/truth/p005.txt"; then echo "the seed changes nothing" >&2; exit 1; fi
grep -q CANARY-SPIKE2 "$work/truth/p005.txt"
echo "another seed gives another page, and the marker is on it"
rm -rf "$work"
