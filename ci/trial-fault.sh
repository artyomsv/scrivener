#!/usr/bin/env bash
# Trial, never merge: one fault for each job. A fault that changes nothing is an error.
set -euo pipefail
lists=deploy/ops/restore-lists.sh
objects=deploy/ops/restore-objects.sh
case $1 in
  # After the yes the false entry is written all the same, as before this change.
  changed-entry-written)
    sed -i 's/else if (named\[i\] != first\[ids\[i\]\]) print "changed " shown >"\/tmp\/changed"/else if (named[i] != first[ids[i]] \&\& (key[i] in there)) print "changed " shown >"\/tmp\/changed"/
      s/^        else {$/        else { if (named[i] != first[ids[i]]) print "changed " shown >"\/tmp\/changed"/' "$lists"
    ;;
  unclear-entry-written) sed -i 's/print "unclear " shown >"\/tmp\/unclear"/{ print "unclear " shown >"\/tmp\/unclear"; print line[i] >"\/tmp\/all"; print key[i] >("\/tmp\/" lists[i] "-taken") }/' "$lists" ;;
  # Two faults in different cases: the newest run is named, and nobody asks about a newer run.
  old-bucket-not-seen)
    sed -i 's/\$(run_time "\$(field run)") can come back/$(read_runs; run_time "$(newest_run)") can come back/
      s/^    ask newer_run .*/    true/' "$lists"
    ;;
  left-try-forgotten) sed -i 's/^      for name in \$OLD_BUCKETS; do/      OLD_BUCKETS="vault control" OLD_VOLUMES=postgres-data\n&/' docs/runbooks/R03-restore.md ;;
  # Two faults in different parts.
  refused-entry-taken)
    sed -i 's/(DOCUMENT|UPLOAD|UNLOCK_METHOD)/(DOCUMENT|UPLOAD|UNLOCK_METHOD|PERIOD)/' "$lists"
    sed -i 's/print key >"\/tmp\/damaged"/print key >"\/tmp\/wrong"/' "$objects"
    ;;
  *) exit 2 ;;
esac
git diff | grep '^[-+]'
count=$(git diff --numstat | awk '{ sum += $1 } END { print sum + 0 }')
case $1 in
  changed-entry-written | old-bucket-not-seen | refused-entry-taken) [[ $count == 2 ]] ;;
  *) [[ $count == 1 ]] ;;
esac
git -c user.name=TEST -c user.email=TEST@localhost commit -qam "$1"
