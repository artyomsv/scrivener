---
headline: After a restore the service deletes again what was deleted after the backup
upgrade: migration
refs: artyomsv/scrivener#324
---
- `after-restore.sql` marks the restored database. Then `vault-service` is not ready until a person has
  confirmed the delete list and its records are gone again: uploads, documents and accounts. It deletes
  by the list only with this mark and only when the list is exactly the one that was confirmed.
- **Update:** start `migrate` as always. Nothing else to do. The migration only adds columns.
- **After a restore, new steps:** start `migrate` before `after-restore.sql` when the backup is older than
  this version, because the script now refuses such a database. Then look at the list with the new command
  `confirm-delete-list`, confirm it with `confirm-delete-list --real <listHash>`, and start the service.
  All steps are in docs/spec/09-build-deploy-operate.md, section 21. The codes are in the runbook R05,
  section 7. A list without files needs the yes too. Section 21 says how you find out whether it is right.
- **Before you change the settings in a restore,** write down the name of the old bucket `control`. Its delete
  list is needed, and the new bucket looks the same when it is empty.
- In a restored database, never start an older version of the service. It does not know the mark and
  would leave the deleted records.
- Not yet: a replaced vault code or recovery key works again after a restore. The log says how many.
