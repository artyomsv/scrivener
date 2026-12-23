#!/usr/bin/env bash
# Java makes site/java-keys.js again, with the code of the crypto part of spike 1. Each byte must be the same.
set -euo pipefail
cd "$(dirname "$0")"
crypto=d2a9e629a128e876d47e11f8e5156d98a2a6f1d934cd3b2868991b1de4134cf1 # branch spike-1-crypto
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

git fetch --quiet --depth 1 origin "$crypto"
# From the top folder: in a subfolder git archive takes only that folder.
git -C ../.. archive "$crypto:spike/crypto" | tar -x -C "$work"
bash "$work/load.sh"
cp java/OwnerKeys.java "$work/java/"
mkdir -p out
java -cp "$work/lib/*" "$work/java/OwnerKeys.java" > out/java-keys.js
cmp out/java-keys.js site/java-keys.js

# Planted fault: one changed digit must be found.
sed '0,/unlockKey: .e/s//unlockKey: '"'"'f/' site/java-keys.js > "$work/planted.js"
if cmp -s site/java-keys.js "$work/planted.js"; then echo "FAILED: nothing was planted"; exit 1; fi
if cmp -s out/java-keys.js "$work/planted.js"; then echo "FAILED: a wrong key passed"; exit 1; fi
echo "Java made the same $(grep -c 'code:' site/java-keys.js) rows"
