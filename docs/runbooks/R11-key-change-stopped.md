# R11: A key change has stopped or does not end

Rules: [part 01, section 16.1](../spec/01-keys-and-sessions.md#161-relock). **Nobody has tried this page on a running stack yet.**

A user replaced a vault code or a recovery key. The vault has a new vault key, and each data key gets it in the background. At the end, the service deletes the old vault key. It does this only when it is sure that no record needs it.

> **Never delete a row of `vault.old_vault_key`, and never change `vault.key_change` by hand.** Without the old key, records can be lost for ever. While it is there, nothing is lost: the vault works, and all records that are whole open.

You cannot see a content, and you do not need one. Never ask the user for a vault code.

## 1. What the log says

Look for `security_alarm` with `failureCode` `key_change_stopped`, and for the line `key_change_stopped` before it.

- **There is a line `key_change_stopped`.** The change has stopped. Its `failureCode` is the reason: section 2.
- **There is no such line near the alarm.** The change is older than 24 hours and did not stop in the last 24 hours: section 3.

The service tries again at each unlock of this vault. So after a repair, the user locks the vault and opens it again. Nothing else is needed.

## 2. The reasons

| `failureCode` | What it means | What to do |
|---|---|---|
| `vault_content_damaged` | The names of the vault do not open | The user writes the name and the persons of the vault again. Then lock and unlock |
| `method_list_damaged` | The key in the memory of the service or the list of the unlock methods is wrong. The vault was closed | The next unlock tests it again. If the alarm `method_list_damaged` comes there: [R06](R06-leak-alarm-breach.md), section 2 |
| `too_many_bad_rows` | Too many data keys do not open with any key | Section 4 |
| `unknown_format` | A newer version of the service wrote a row, or somebody changed it | Is an older version running than last week? Then go back to the newer one ([release.md](release.md)). Else section 4, with the rows of the lines `record_format_unknown` |
| `old_key_differs` | The stored old vault key is not the one that the service has in memory | Somebody wrote to the database, or it is an own fault. Make a backup now. Then [R06](R06-leak-alarm-breach.md), section 4 |
| `too_many_old_rows`, `rows_left`, `not_as_written` | A fault in our code | Make a backup now. Report it with all lines `key_change_...` of this time |

## 3. Older than 24 hours, and no stop in this time

The change goes on only while the vault is open.

1. Look for lines `key_change_step_ended`. They have the number of rows and the time. If they come, it works. Ask the user to leave the vault open for some minutes.
2. Look for lines `key_change_step_failed`. The fault is in `errorClass`, `sqlState` or in the line before. Repair this first. The service tries again by itself, at the latest after 1 minute.
3. No line at all while the vault is open: look if the line `instance_lock_lost` is there ([part 01, section 11.4](../spec/01-keys-and-sessions.md)). Else report it as a fault.

## 4. Data keys that do not open

Each such row has one line `security_alarm` with `old_row_unreadable`, a `dataKeyId` and a `recordType`. After 500 lines there is only one more line with the `count` of the others.

1. **Make a backup now**, and keep the older ones. Do not let them end. An older one can have the good row.
2. Find out who wrote to the database, and when. No reason found: [R06](R06-leak-alarm-breach.md), section 4.
3. Restore the last good backup into **another** database, never into the live one (part 09, section 21).
4. Compare the row with this ID in both databases. The columns `id`, `vault_id`, `record_type`, `record_id`, `part` and `version` must be the same.
5. The row in the backup is good only if its `epoch` is the epoch of the old vault key or of the new one (`old_epoch` and `new_epoch` in `vault.old_vault_key` of the live database). Then copy **only** `locked_key` into the live row. Never copy the `epoch`: the database refuses it with `old epoch`, and the service needs no right epoch, because it tries both vault keys and then writes the epoch itself. Never switch off a trigger.

   ```sql
   -- in the database of the backup
   SELECT epoch, encode(locked_key, 'hex') FROM vault.data_key WHERE id = '<dataKeyId>';
   -- in the live database, with the text from above
   UPDATE vault.data_key SET locked_key = decode('<text>', 'hex') WHERE id = '<dataKeyId>';
   ```
6. The user locks the vault and opens it again. The service tests the row again and brings the change to its end.

If no backup has a good row, this record is lost. The service then ends the change only when max 3 rows are bad, with max one of each `recordType`. If more are bad, the change stays stopped. This is a decision for the owner of the system together with the user: the user can delete the documents that do not open. After this, the change can end.
