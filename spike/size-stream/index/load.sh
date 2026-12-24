#!/usr/bin/env bash
# Loads the libraries and the two German word sources into lib/, and checks each file.
# Jars: the SHA-256 that Maven Central publishes. It publishes none for protobuf-java and jsr305, so these two were
# compared with the published SHA-1, and the SHA-256 comes from that file. Packages: the hash in the package list of Ubuntu 24.04.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p lib

central=https://repo1.maven.org/maven2
ubuntu=http://archive.ubuntu.com/ubuntu/pool
curl -sSfL --retry 3 --output-dir lib --remote-name-all \
  "$central/org/apache/lucene/lucene-core/10.6.1/lucene-core-10.6.1.jar" \
  "$central/org/apache/lucene/lucene-analysis-common/10.6.1/lucene-analysis-common-10.6.1.jar" \
  "$central/com/google/crypto/tink/tink/1.24.0/tink-1.24.0.jar" \
  "$central/com/google/code/gson/gson/2.13.2/gson-2.13.2.jar" \
  "$central/com/google/protobuf/protobuf-java/4.33.6/protobuf-java-4.33.6.jar" \
  "$central/com/google/errorprone/error_prone_annotations/2.41.0/error_prone_annotations-2.41.0.jar" \
  "$central/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar" \
  "$ubuntu/main/i/igerman98/wngerman_20161207-12_all.deb" \
  "$ubuntu/universe/d/debian-handbook/debian-handbook_11.20220922_all.deb"
(cd lib && sha256sum -c ../files.sha256)

mkdir -p lib/words
dpkg-deb -x lib/wngerman_20161207-12_all.deb lib/words
dpkg-deb -x lib/debian-handbook_11.20220922_all.deb lib/words
