#!/usr/bin/env bash
# Sends the dump of one database, locked with age, to the backup place as one stream
# (docs/spec/09-build-deploy-operate.md, section 20.2, step 1). No part writes a file.
#   dump-stream.sh <file with the public key> <remote:path of rclone>
# PostgreSQL: the PG* variables of libpq. The remote: the configuration of rclone.
# Output: the hash of the dump and the hash of the stored object. An error is one fixed code; the
# messages of the tools name hosts and tables, so nobody sees them.
set -euo pipefail

: "${PGDATABASE:?name of the database}"
recipient=${1:?file with the public key}
target=${2:?remote and path}

fail() {
  echo "dump-stream.sh: $1" >&2
  exit 1
}

# rclone uploads parts of 5 MiB from memory. S3 permits 10,000 parts, so a dump has max 48 GiB.
store() { # path
  rclone rcat --s3-no-check-bucket "$1" >/dev/null 2>&1
}

# Prints both hashes and the exit code of each part. Output 3 leads around the pipe.
send() {
  set +e
  {
    pg_dump -w --format=custom --no-unlogged-table-data 2>/dev/null |
      tee >(sha256sum | sed 's/^/dump /' >&3) 2>/dev/null |
      age --encrypt --recipients-file "$recipient" 2>/dev/null |
      tee >(sha256sum | sed 's/^/object /' >&3) 2>/dev/null |
      store "$target"
    echo "codes ${PIPESTATUS[*]}" >&3
  } 3>&1
}

hash_of() { # dump or object
  sed -nE "s/^$1 ([0-9a-f]{64}) .*/\1/p" <<<"$result"
}

result=$(send)
read -r dumped hashed locked hashed_again stored < <(sed -n 's/^codes //p' <<<"$result")
# A part that fails also breaks the parts before it. So the last one in the pipe is the cause.
[[ $stored == 0 ]] || fail upload_failed
[[ $hashed_again == 0 ]] || fail hash_failed
[[ $locked == 0 ]] || fail encrypt_failed
[[ $hashed == 0 ]] || fail hash_failed
[[ $dumped == 0 ]] || fail dump_failed
dump=$(hash_of dump)
object=$(hash_of object)
[[ -n $dump && -n $object ]] || fail hash_failed

# When pg_dump dies, the others see only an end of the input, so a cut dump is stored as well. This
# small object comes last. The dump is good only if it is there and its hash fits: beside a cut
# dump that replaced a good one, the old hash is still there.
printf '%s  %s\n' "$object" "${target##*/}" | store "$target.sha256" || fail upload_failed
echo "dump $dump"
echo "object $object"
