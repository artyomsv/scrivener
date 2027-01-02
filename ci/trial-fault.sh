#!/usr/bin/env bash
# Trial, never merge. Plants one fault in the restore script and commits it on the runner.
set -euo pipefail
ops=deploy/ops
case $1 in
  live-list-left-out)
    sed -i 's/^  read_live$/&\n  : >\/tmp\/live-list/' $ops/restore-lists.sh ;;
  dumps-of-two-runs)
    sed -i 's/|| fail dumps_of_two_runs/|| true/' $ops/restore-database.sh ;;
  full-database)
    sed -i 's/^is_empty() {.*/&\n  echo t \&\& return 0/; s/IF NOT (\$empty) THEN/IF false THEN/' $ops/restore-database.sh ;;
  removed-forgotten)
    sed -i '/s#^(\[0-9\]+);(\[0-9-\]{10}\/vault\//d; s/\(from, *key\)/\1/' $ops/restore-objects.sh ;;
  opened-dump-on-disk)
    sed -i 's/^    age --decrypt --identity <(key_as_file) 2>\/dev\/null |$/&\n    tee \/var\/tmp\/TEST-dump |/; s/== "0 0 0 0" /== "0 0 0 0 0" /' $ops/restore-database.sh
    sed -i 's/^    entrypoint: \[\/ops\/restore.sh\]$/&\n    volumes: [\/var\/tmp]/' deploy/local/compose.restore.yml ;;
  no-after-restore)
    sed -i '/^  psql .*after-restore.sql/,/fail after_restore_failed$/d; /restored_at IS NOT NULL AND confirmed_list/,/fail after_restore_failed$/d' $ops/restore-database.sh ;;
  *) exit 1 ;;
esac
git diff
! git diff --quiet
bash -n $ops/restore-database.sh && bash -n $ops/restore-objects.sh && bash -n $ops/restore-lists.sh
git -c user.name=TEST -c user.email=test@localhost commit -qam "TEST fault $1"
