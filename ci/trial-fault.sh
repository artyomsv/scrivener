#!/usr/bin/env bash
# Trial, never merge: one fault for each job. A fault that changes nothing is an error.
set -euo pipefail
lists=deploy/ops/restore-lists.sh
objects=deploy/ops/restore-objects.sh
case $1 in
  # After the yes the false entry is written all the same, as before this change.
  changed-entry-written)
    sed -i 's/else if (named\[i\] != first\[ids\[i\]\]) print "changed " shown >"\/tmp\/changed"/else if (named[i] != first[ids[i]] \&\& there[key[i]] != "") print "changed " shown >"\/tmp\/changed"/
      s/^        else {$/        else { if (named[i] != first[ids[i]]) print "changed " shown >"\/tmp\/changed"/' "$lists"
    ;;
  newest-run-named) sed -i 's/\$(run_time "\$(field run)") can come back/$(read_runs; run_time "$(newest_run)") can come back/' "$lists" ;;
  unclear-entry-written) sed -i 's/print "unclear " shown >"\/tmp\/unclear"/{ print "unclear " shown >"\/tmp\/unclear"; print line[i] >"\/tmp\/all"; print key[i] >("\/tmp\/" lists[i] "-taken") }/' "$lists" ;;
  # Three faults in different cases: the newest run is named, nobody asks about a newer run, and the runbook
  # deletes the bucket of now.
  old-bucket-not-seen)
    sed -i 's/\$(run_time "\$(field run)") can come back/$(read_runs; run_time "$(newest_run)") can come back/
      s/^    ask newer_run .*/    true/' "$lists"
    sed -i 's/^      in_use=.*/      in_use=/' docs/runbooks/R03-restore.md
    ;;
  left-try-forgotten) sed -i 's/for name in \$OLD_BUCKETS;/for name in vault control;/; s/for name in \$OLD_VOLUMES;/for name in postgres-data;/' docs/runbooks/R03-restore.md ;;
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
  old-bucket-not-seen) [[ $count == 3 ]] ;;
  unclear-entry-written | newest-run-named) [[ $count == 1 ]] ;;
  *) [[ $count == 2 ]] ;;
esac
git -c user.name=TEST -c user.email=TEST@localhost commit -qam "$1"
