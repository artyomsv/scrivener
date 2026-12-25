#!/usr/bin/env bash
# The OpenAPI file in Git is the one that the code makes (docs/spec/03, section 16). When it is old,
# the new one is in build/openapi/, and CI keeps it as a part of the artifact "java-fast-reports".
set -euo pipefail
cd "$(dirname "$0")/.."

file=ui/src/api/openapi.json
new=$PWD/build/openapi/openapi.json
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

copy_of_head() {
  mkdir "$1"
  git archive HEAD | tar -x -C "$1"
}

make_file() { # folder, more Gradle arguments...
  local folder=$1
  shift
  (cd "$folder" && ./gradlew :vault-service:openApiFile "$@" --console=plain)
}

red=0

# The folder of CI has the build already.
make_file .
mkdir -p "$(dirname "$new")"
cp "$file" "$new"
if git show "HEAD:$file" >"$work/in-git" 2>/dev/null && cmp -s "$work/in-git" "$new"; then
  echo "OK: $file is the one that the code makes"
else
  diff -u "$work/in-git" "$new" || true
  echo "FAIL: $file is old. Run ./gradlew :vault-service:openApiFile, or take it from the artifact" >&2
  red=1
fi

# Another folder and no build cache give the same bytes.
copy_of_head "$work/copy"
rm -f "$work/copy/$file"
make_file "$work/copy" --no-build-cache
cmp "$new" "$work/copy/$file" || fail "a second build gives another file"
echo "OK: two builds give the same file"

# A changed record gives another file, so the first check would find it.
record=$work/copy/vault-service/src/main/java/docvault/service/web/PublicConfig.java
sed -i 's/String appName,/String plantedName,/' "$record"
grep -q 'plantedName' "$record" || fail "nothing was planted"
make_file "$work/copy" --no-build-cache
if cmp -s "$new" "$work/copy/$file"; then fail "a changed record gives the same file"; fi
grep -q '"plantedName"' "$work/copy/$file" || fail "the planted field is not in the file"
echo "OK: a changed record gives another file"

[ "$red" -eq 0 ] || fail "see above"
