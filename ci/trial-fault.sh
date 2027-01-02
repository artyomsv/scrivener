#!/usr/bin/env bash
# Trial, never merge: one fault for each job. A fault that changes nothing is an error.
set -euo pipefail
lists=deploy/ops/restore-lists.sh
case $1 in
  # The script asks, and after the yes the entry is written all the same, as before this change.
  denied-entry-written) sed -i 's/^  leave_out_other_tasks$/  true/' "$lists" ;;
  yes-not-checked) sed -i 's/^    \[\[ \$asked == .*/    true/' deploy/ops/restore.sh ;;
  # The number that a person writes down has the left out entry too.
  old-number) sed -i '/^  show_entries$/d; s/^  check_last_copy$/  show_entries\n  check_last_copy/' "$lists" ;;
  *) exit 2 ;;
esac
git diff | grep '^[-+]'
[[ $(git diff --numstat | awk '{ sum += $1 } END { print sum + 0 }') == 1 ]]
git -c user.name=TEST -c user.email=TEST@localhost commit -qam "$1"
