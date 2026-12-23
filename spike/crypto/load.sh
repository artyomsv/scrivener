#!/usr/bin/env bash
# Loads the Tink jars and the RFC 9180 vector file into lib/, and checks each file.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p lib

central=https://repo1.maven.org/maven2
curl -sSfL --retry 3 --output-dir lib --remote-name-all \
  "$central/com/google/crypto/tink/tink/1.24.0/tink-1.24.0.jar" \
  "$central/com/google/code/gson/gson/2.13.2/gson-2.13.2.jar" \
  "$central/com/google/protobuf/protobuf-java/4.33.6/protobuf-java-4.33.6.jar" \
  "$central/com/google/errorprone/error_prone_annotations/2.41.0/error_prone_annotations-2.41.0.jar" \
  "$central/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar"
(cd lib && shasum -a 256 -c ../jars.sha256)

# The vector file of the RFC authors, at the commit that part 01, section 21.1 names.
# It is not copied into this repository: 5.9 MB.
curl -sSfL --retry 3 -o lib/rfc9180.json \
  https://raw.githubusercontent.com/cfrg/draft-irtf-cfrg-hpke/5f503c564da00b0687b3de75f1dfbdfc4079ad31/test-vectors.json
echo '61fc662f01996cd06d713dacf5e133167bd309a1f329442d53f1e21a47b3ede6  lib/rfc9180.json' | shasum -a 256 -c
