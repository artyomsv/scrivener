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

It is good again when `object_purge_ended` came after it and no new `object_purge_failed` came for 1 hour. **No new line alone does not mean that it is good:** a long fault of the small round has a line only at its start, when its `failureCode` changes, and at its end. While a fault of the small round lasts, deleted files have no line. The line at its end has their number. `object_purge_ended` comes when a file was deleted and at the end of a fault, there also with `count` 0.

If the fault is there for more than 24 hours, deleted files are still in the storage. Tell the owner of the system: the time limit for deletions (NFR-55) runs.

**`object_give_up_failed`** is another line, with the level WARN: the write of a file failed, and the service could not mark its row. If the row is still `WRITING`, `ObjectPurge` takes it when it is 1 hour old (L18). If not, the write ended well and only its answer was lost, so nothing is to do. One line needs nothing. Many lines mean a fault of the database: look at the log of PostgreSQL at this time.

## 2. The log has `object_garbage_stopped` or `object_garbage_not_counted`

Once a day the service compares the bucket `vault` with the database. `object_garbage_stopped` says that files and rows do not fit together, or that nobody could count them. There is no alarm for the two lines yet (artyomsv/scrivener#641), so look for them yourself. The service deletes such files only when the flag `delete-object-garbage` is on. It is off by default. **After this line it deletes none, until you start `release-garbage`.** Only `list_failed` is different: it stops one round, and the next full count goes on by itself.

| `failureCode` | What it means | What to do |
|---|---|---|
| `too_many` | `withoutRow` is higher than the limit | Do the steps below |
| `no_rows` | The database knows no complete file, but the bucket has files | Do the steps below. Often it is the wrong or an empty database |
| `storage_empty` | The database knows complete files, but the bucket has none | **Documents can be lost or in another bucket.** Look at `docvault.storage.buckets.vault` and at the bucket itself. If it is really empty, stop the service and restore the files (part 09, section 21) |
| `row_came` | A file had no row at the count and has one now | Do the steps below. Somebody works in the database |
| `not_released` | The deletion stands still, and nobody has looked yet. The reason is an earlier stop, a restore, or that the installation is older than this function | Look for an earlier line with another code. If there is one, do its row of this table. If there is none, do the steps below: they are the check before the first deletion |
| `list_failed` | S3 or the database gave no complete answer | See "Nobody could count" below. The service tries again after 1 hour |

**Do not turn on the flag before both are true** (artyomsv/scrivener#331):

1. A person hears of a stop: the alarm of artyomsv/scrivener#641 works.
2. Somebody has seen a deletion by age in a real S3.

Then read `object_garbage_counted` of some weeks first. With the flag on, the line `object_garbage_stopped` with `not_released` comes each day until you start `release-garbage`. Only a new installation has no such stop.

Steps for `too_many`, `no_rows`, `row_came` and `not_released`:

1. Ask who restored a database or changed a setting of `docvault.db.*` or `docvault.storage.*` in the last days.
2. If the database is an old one, stop the service. Do not delete a file. The files without a row can belong to newer documents, and a newer backup can still name them.
3. If the database is the right one, write down `files` and `withoutRow` of the last days. A number that grows each day is a fault of the service: report it with these lines.
4. Look at the names before you end the stop. **The wait goes on during a stop, so files that wait for more than 7 days can go directly after it.** The log has no names. This query has them, with the login of the worker or of the superuser in the database `docvault`:

   ```sql
   SELECT object_name, since, since < now() - interval '7 days' AS can_go_now
     FROM ops.unknown_object ORDER BY since;
   ```

   In the bucket `vault` the key of such a file is `o/<object_name>`. S3 shows its date and size, but nobody can open it. The table holds max 1,000 names. `leftOut` in the log says how many more there are.
5. Only when the database is the right one and you know why the files have no row, end the stop. Give the number `withoutRow` of the last line:

   ```bash
   docker compose -f deploy/local/compose.yml run --rm --no-deps vault-service release-garbage 0
   ```

   Replace `0` with this number. With the flag on, **the next round deletes the old ones of these files for ever.** One file more than this number stops it again. The answer `not_stopped` means that nothing was stopped, and nothing has changed. The answer `higher_than_count` means that your number is higher than the one of the last count. Then nothing has changed either: read the number again.

**The end of `storage_empty`.** It stops the deletion too. When its cause is gone and the database is the right one, do steps 4 and 5.

**Nobody could count (`list_failed`).** One line alone is no danger for the files, and you do not need `release-garbage` for it. If it comes again after 1 hour:

1. Look for `object_purge_failed`, `storage_away` or `database_fault` near this line. If one is there, use its code: section 1 has the table for the first two.
2. The line can also be alone. Then look at `errorClass` in the line itself. When it ends with `ObjectStoreException`, S3 is the cause. Else it is the database or the service: look at the log of PostgreSQL at this time.
3. For S3, look at the rights of the key of the service first. The count needs the right to **list the objects** of the bucket `vault` (`s3:ListBucket`). The deletions need only the right to list the versions (`s3:ListBucketVersions`), so they can go on while the count fails.
4. Then look at the log of S3 at this time. It shows the refused or broken list.

**Nobody could count for 3 days (`object_garbage_not_counted`).** It comes together with `list_failed` when the last full count is older than 3 days. Until a count works, nobody sees whether files and rows still fit together, and no file without a row goes. Do the steps above on the same day, but not the last one. It is good again when `object_garbage_counted` comes. When the database gives no answer at all, this line cannot come: then look for `database_fault`.

**All waits start again** when the last full count is older than 2 days. So after a longer fault no file goes for 7 days.

`object_garbage_counted` is the good line. `withoutRow` up to 3 is no fault. `otherKeys` should be 0: another number means that somebody else writes into this bucket.

## 3. After a restore

These steps are a must. Without them the service can take an old database for the right one.

1. Do the whole restore as in [R03](R03-restore.md). Its script runs `deploy/ops/after-restore.sql` before the first start of the service, and this gives the database a new ID. **Without it, the marker of the bucket stays old, and the wait of 35 days for files without a row does not start.** If you restored by hand into a database that was restored before, set `made_for` in `ops.installation` to empty first. Else the script can keep the old ID (part 02, section 12.4).
   The script also takes back each account deletion that was only planned, because the person can have cancelled it after the backup. It prints how many: `planned account deletions taken back: 1`. It names nobody. **When the number is not 0, tell all users: who still wants the deletion must ask again, and the 7 days start again. When the flag `account-deletion` is on, tell them also at 0:** a person can have asked after the backup, and this request is lost without a trace. A deletion that runs already goes on. Never run the script again after step 3: it would take back a new request. **Without the script, a deletion that the person cancelled after the backup can delete all keys for ever.** If the service has started already without it, do not run it now: stop the service and begin again with R03, section 2. All limits are in [part 09, section 21](../spec/09-build-deploy-operate.md#21-restore).
2. Do not start `release-garbage`. The script has stopped the deletion of files without a row, and it stays stopped until step 4. Without the script this stop is missing: then turn off the flag `delete-object-garbage` first.
3. Bring the delete list together and confirm it ([R03](R03-restore.md), sections 7 and 8). Without this the service is not ready (section 7). Then start the service and read the line `object_garbage_counted` or `object_garbage_stopped`. Compare `files` with the number of objects that you copied back, and look at `withoutRow`.
4. Only when a person has compared both and the database is the right one, start `release-garbage` as in section 2.

## 4. The start stops with `upload_limit_not_valid`

`docvault.upload.unfinished` is shorter than 1 hour. The daily work deletes a write that is older than this time, so a shorter time could delete an upload that still runs.

Set it to 1 hour or more, or remove it: the default is 1 hour. Then start the service again.

## 5. The log has `deletion_run_failed` with `VaultBusyException`

A deletion is due for more than 24 hours, and its vault was busy again in this round. `count` is the number of all tasks with a fault in this round. The line can come each minute until the deletion works. The other deletions go on.

The line names only the first fault of the round. So another fault can hide this one.

1. Wait 10 minutes. A key change can hold a vault for a short time. When the line stops, nothing is left to do.
2. If it goes on, look for a key change of this vault that still runs or was stopped. It takes the vault again and again in many short transactions, and this is more likely than one long one. Then look in PostgreSQL at `pg_stat_activity` for a transaction that is open for a long time.
3. Restart the service. This ends its transactions, and the next round does the deletion.

## 6. The log has `account_login_not_deleted`

An account is deleted, but its login is still in Keycloak. The keys, files and rows of the person are gone, and the entry is in the delete list. Only the login and the row of the user wait. The service tries again each minute, and the other deletions go on. The line names no person, and nobody needs to know who it is.

`failureCode` says why. All codes and their repair are in the table of [part 09, section 11.1](../spec/09-build-deploy-operate.md#111-clients).

1. With `unreachable`, look if Keycloak runs. When it is back, the next round ends the work, and the line stops.
2. With `right_missing`, look first if a proxy blocks `/admin` or the method `DELETE`. With `token_refused`, do [R10, section 3](R10-update.md#3-the-log-has-accounts_scope_missing).
3. **Do not delete the login by hand in Keycloak to make the line stop.** After the repair the service does it alone. If somebody has deleted it already, this is no fault: the service sees it and ends the work.
4. The login is gone when the service runs, and for 5 minutes neither this line nor `deletion_run_failed` came. 5 minutes can be too short when many accounts wait and Keycloak is slow: each account can then need almost 40 seconds ([part 02, section 14.2](../spec/02-data-model.md#142-account)). The last row of the work goes about 10 minutes later. **When only this line stops, the login can still be there.** While the service is stopped, nobody asks Keycloak, and no line comes at all. While S3 is away, or the bucket `control` is away or closed, nobody asks Keycloak either. Then `deletion_run_failed` comes each minute: repair this fault first. The table of section 1 has its codes.

`deletion_run_failed` with `MissingEntryException` is another fault: the service wrote an entry into the bucket `control` and did not find it again. The account is gone, and only the row of the task waits. Look if something deletes or moves files in this bucket.

## 7. After a restore: the log has `after_restore_waits`

Rules: [part 02, section 14.3](../spec/02-data-model.md#143-delete-list). The service runs in a restored database and is not ready. It deletes nothing until a person has confirmed the delete list. It looks again each minute, so after your repair you need no restart. A new line comes only when the reason changes.

| `failureCode` | What to do |
|---|---|
| `not_confirmed` | Stop the service and do [R03](R03-restore.md), sections 7 and 8. A list with 0 files needs the yes too. **Look into the old live bucket from before the restore, and not into the one in the settings:** the new one is empty and has `installation.json` too. Except after `mark-storage --real --replace` on the old live bucket: then it is the one in the settings, and it has the live list already |
| `list_changed` | The list is not the one that was confirmed. **Find out who changed the bucket `control`.** Look at the list again with `confirm-delete-list`, then confirm it again |
| `list_is_read` | Wait. A list with many files needs some minutes |
| `deletions_open` | The records are being deleted. If it stays for more than 10 minutes, look for `deletion_run_failed` (sections 1 and 5). A file whose upload ran at the time of the backup can need 1 hour |
| `key_unknown`, `entry_too_large`, `entry_not_valid` | Start `confirm-delete-list`. `entryId` in `delete_list_refused` is the name of the file. Compare it with the same file in the other copy of the list. A key of a wrong form has no `entryId`: look at the names in the bucket. **Never delete an entry only to make the service start:** its record would stay |
| `target_unknown` | Mostly a newer version of the service wrote this entry. Start this version |
| `too_many_files` | Report it. No list has more than 20,000 files in 40 days |
| a fault of S3, for example `unreachable` | The table of section 1 |

`after_restore_left_out` says how many replaced vault codes and recovery keys are back. Do section 8 also without this line. The service does not wait for them.

It is good when `after_restore_ended` came and the service is ready.

## 8. After a restore: an old vault code or recovery key is back

Rules: [part 01, section 6.2](../spec/01-keys-and-sessions.md#62-check-value-of-the-method-list). A person had replaced a vault code or a recovery key after the backup. The restore brought the old one back, and the new one is gone. The service refuses the old one while another method of the vault works. If each method is an old one, all of them work.

1. Find the logins. Do this after each restore, as the PostgreSQL superuser in the database `docvault`. The answer has the IDs of the logins in Keycloak. Write them into no issue and no chat:

   ```sql
   SELECT sub, vault_id, count(*) FROM vault.deletion_task
    WHERE target_type = 'UNLOCK_METHOD' AND state = 'PLANNED' GROUP BY sub, vault_id;
   ```

   No row: no old method is back, and you are done. `vault_id` is the ID in the lines `old_method` of the check (R03, section 9). For each `sub`, find the person: in the admin console of Keycloak, realm `docvault` > Users, open a user and compare the field ID. This gives the user name. Your list outside the repository has the contact ([R09](R09-new-user-lost-factor.md), section 2).

2. Tell each person: "The newest vault code or recovery key does not work any more. Use the other one. If you replaced both, the old ones work again: somebody who knows an old one can use it too, together with your login. Replace them as soon as the app offers it." Who thinks that somebody knows the old code also changes the password of the login now.
3. **A person says that nothing opens the vault.** Then this person replaced one method, and does not have the other one any more. The old one can open the vault, but the service refuses it. First make sure that it is the right person: meet or call the person, and never act on a mail alone. A thief with the old code would ask for the same. Then:

   ```bash
   psql -X -d docvault -v sub=<ID of the login> -f deploy/ops/permit-old-methods.sql
   ```

   It works at once, without a new start. Each unlock writes `OLD_METHOD_USED` to the access log of the person.

   - **The answer is "this login has no old method".** The ID is wrong: compare it with the answer of step 1. If it is right, first ask the person to try the vault code and the recovery key from before the backup. The entry of a replaced method can be missing in the delete list (older than 40 days, or a gap in the copy). Then the old one works without a sign, and the newest one does not. **Nobody deletes the account before this is tried.** If they do not open the vault either, the restore is not the reason, and the script cannot help: [R09](R09-new-user-lost-factor.md), section 5.
   - **The vault still does not open.** The person has perhaps only the newest code, and the script permits only the old ones. Ask for the old one.
4. **Take a permit back** when it was the wrong person, or when the person has found the other key again:

   ```bash
   psql -X -d docvault -v sub=<ID of the login> -v back=yes -f deploy/ops/permit-old-methods.sql
   ```

   Then the old one is refused again, and the other one works. The script does not lock a vault that is open. So when it was the wrong person, first do [R09](R09-new-user-lost-factor.md), section 4, steps 1 and 2. Do not use it for a permit from before another restore: a method of this permit can be on the new delete list.

It is good when each of them has opened the vault. The tasks stay until the methods are replaced, and nothing waits for them.

## 9. The log has `security_alarm` with `false_delete_entry`, or `delete_list_not_checked`

Rules: [part 02, section 14.3](../spec/02-data-model.md#143-delete-list). An entry of the delete list names something that still lives, and nobody deletes it. Now it does nothing. **After the next restore it would delete this upload, document, account or method.** The service changes nothing by itself. `entryId` is the name of the file, and `targetType` says what it names.

1. Find the file: `deleted/<day>/<entryId>.json` in the bucket `control`. The day is not in the log, so search for the name.
2. Find out how it came there. There are two harmless reasons:
   - The database is a restored one, and somebody started it without `after-restore.sql`, or with a version that made no task for an `UNLOCK_METHOD`. Then the entry is right, and the target should be gone. Do not remove the entry. For an account, an upload or a document: the restore was not done as in [R03](R03-restore.md), so do it again. For an `UNLOCK_METHOD`: an old method works and its user does not know it, so do step 2 of section 8.
   - Somebody copied files of another installation into this bucket.
3. Else somebody wrote into the bucket who should not. Go to [R06](R06-leak-alarm-breach.md), key "app" of S3.
4. Only when the entry is false: copy the file to a safe place, then delete it in the bucket, with all versions.

`delete_list_not_checked` means that the service could not read the list or one entry. `failureCode` is the one of section 7 or a fault of S3, and `entryId` names the first bad file. The other files were still looked at. After you have repaired this one, the next look names the next one. Without `entryId` it is no single file: with `key_unknown` and `too_many_files` the look still went on, and with each other code S3 or the database was away and the look ended. After a fault of S3 or of the database the service looks again after an hour.

- **S3 does not give out one file, for example `other` or `access_denied`:** the service never writes such a file. Somebody can have written it with another key, or into an archive. Do steps 1, 3 and 4. If nobody can read it, write down its name, size and time in place of the copy. A short fault of S3 is gone in the next look.
- Repair it now: with such a file the service would not become ready after a restore, and `confirm-delete-list` names only the fault and not this file.

It is good when `delete_list_checked` has `withTarget` 0 **and no `delete_list_not_checked` came directly before it**. With `too_many_files` the service looked only at the oldest 20,001 files, so a false entry can be in the others. The line `delete_list_checked` comes an hour after a start and then once a day.
