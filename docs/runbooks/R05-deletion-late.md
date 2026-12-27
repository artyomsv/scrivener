# R05: Deletion late

Rules: [part 02, section 12.3](../spec/02-data-model.md) and [part 09, section 13](../spec/09-build-deploy-operate.md). **Nobody has tried this page on a running stack yet.** The alarm "Deletion late" and the account deletion without a login come with artyomsv/scrivener#638.

> **Never delete a row or a file by hand** to make a line of the log go away. A row without its file is only untidy. A file without its row is found only by a list of the whole bucket.

## 1. The log has `object_purge_failed`

The daily work, or the small round every 60 s for failed uploads, could not delete some old files. `count` is the number of faults, `failureCode` is the first one. Nothing is lost: the rows stay. The service tries the daily work again after 1 hour, and the small round after 5 minutes. The next good round does all of it.

| `failureCode` | What to do |
|---|---|
| `unreachable` | Look if S3 runs and if the service reaches it. One line alone needs nothing |
| `tls` | Look at the certificate of S3 and at `docvault.storage.ca` |
| `access_denied` | The key of the service needs the rights to list and to delete, also old versions, in both buckets |
| `no_such_bucket`, `region_mismatch`, `address_refused` | Look at the settings `docvault.storage.*` |
| `wrong_bucket` | The marker of the bucket is missing or is not ours. **First look at the names of the buckets.** Use `mark-storage` only as part 02, section 12.4 says |
| `other` | Look at the log of S3 at this time |
| no code | A fault of the service or of the database. Look at the lines before this one |

It is good again when `object_purge_ended` came after it and no new `object_purge_failed` came for 1 hour. **No new line alone does not mean that it is good:** a long fault of the small round has a line only at its start, when its `failureCode` changes, and at its end. `object_purge_ended` comes when a file was deleted and at the end of a fault, there also with `count` 0.

If the fault is there for more than 24 hours, deleted files are still in the storage. Tell the owner of the system: the time limit for deletions (NFR-55) runs.

## 2. The log has `object_garbage_stopped`

Once a day the service compares the bucket `vault` with the database. This line says that files and rows do not fit together, or that nobody could count them. There is no alarm for it yet (artyomsv/scrivener#641), so look for this line yourself. **The service deletes no such file today. It only counts.**

| `failureCode` | What it means | What to do |
|---|---|---|
| `too_many` | `withoutRow` is higher than the limit | Do the steps below |
| `no_rows` | The database knows no complete file, but the bucket has files | Do the steps below. Often it is the wrong or an empty database |
| `storage_empty` | The database knows complete files, but the bucket has none | **Documents can be lost or in another bucket.** Look at `docvault.storage.buckets.vault` and at the bucket itself. If it is really empty, stop the service and restore the files (part 09, section 21) |
| `list_failed` | S3 or the database gave no complete answer | See "Nobody could count" below. The service tries again after 1 hour |

Steps for `too_many` and `no_rows`:

1. Ask who restored a database or changed a setting of `docvault.db.*` or `docvault.storage.*` in the last days.
2. If the database is an old one, stop the service. Do not delete a file. The files without a row can belong to newer documents, and a newer backup can still name them.
3. If the database is the right one, write down `files` and `withoutRow` of the last days. A number that grows each day is a fault of the service: report it with these lines.

**Nobody could count (`list_failed`).** One line alone needs nothing. If it comes again after 1 hour:

1. Look for `object_purge_failed`, `storage_away` or `database_fault` near this line. If one is there, use its code: section 1 has the table for the first two.
2. The line can also be alone. Then look at `errorClass` in the line itself. When it ends with `ObjectStoreException`, S3 is the cause. Else it is the database or the service: look at the log of PostgreSQL at this time.
3. For S3, look at the rights of the key of the service first. The count needs the right to **list the objects** of the bucket `vault` (`s3:ListBucket`). The deletions need only the right to list the versions (`s3:ListBucketVersions`), so they can go on while the count fails.
4. Then look at the log of S3 at this time. It shows the refused or broken list.

`object_garbage_counted` is the good line. `withoutRow` up to 3 is no fault. `otherKeys` should be 0: another number means that somebody else writes into this bucket.

## 3. After a restore

These steps are a must. Without them the service can take an old database for the right one.

1. Run `deploy/ops/after-restore.sql` before the first start of the service ([part 09, section 21](../spec/09-build-deploy-operate.md), step 6). It gives the database a new ID. **Without it, the marker of the bucket stays old, and the wait of 35 days for files without a row does not start.**
2. Keep the deletion of files without a row off. Today it is always off, because it is not built yet.
3. Start the service and read the line `object_garbage_counted` or `object_garbage_stopped`. Compare `files` with the number of objects that you copied back, and look at `withoutRow`.
4. Only when a person has compared both and the database is the right one, the deletion may be switched on.

## 4. The start stops with `upload_limit_not_valid`

`docvault.upload.unfinished` is shorter than 1 hour. The daily work deletes a write that is older than this time, so a shorter time could delete an upload that still runs.

Set it to 1 hour or more, or remove it: the default is 1 hour. Then start the service again.

## 5. The log has `deletion_run_failed` with `VaultBusyException`

A deletion is due for more than 24 hours, and its vault was busy again in this round. `count` is the number of all tasks with a fault in this round. The line can come each minute until the deletion works. The other deletions go on.

The line names only the first fault of the round. So another fault can hide this one.

1. Wait 10 minutes. A key change can hold a vault for a short time. When the line stops, nothing is left to do.
2. If it goes on, look for a key change of this vault that still runs or was stopped. It takes the vault again and again in many short transactions, and this is more likely than one long one. Then look in PostgreSQL at `pg_stat_activity` for a transaction that is open for a long time.
3. Restart the service. This ends its transactions, and the next round does the deletion.
