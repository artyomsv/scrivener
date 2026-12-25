#!/usr/bin/env bash
# Says for each Flyway file of this commit if the version before it still works after it: the class
# "previous-images" or "restore" (part 11, section 11.6). A file that breaks older versions must
# replace the function ops.oldest_app_schema(). Needs Node and Git.
# Exit code 0: all is right. 1: a file is wrong. 2: the files could not be read.
set -euo pipefail

exec node "$(dirname "$0")/../tools/migrations/check.mjs"
