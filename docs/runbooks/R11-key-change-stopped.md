# R11: A key change has stopped or does not end

Rules: [part 01, section 16.1](../spec/01-keys-and-sessions.md#161-relock). **Nobody has tried this page on a running stack yet.** On 1 January 2027 it was compared with the code. Tests prove the SQL of section 4, step 5, and what the service does after it.

A user replaced a vault code or a recovery key. The vault has a new vault key, and each data key gets it in the background. At the end, the service deletes the old vault key. It does this only when it is sure that no record needs it.

> **Never delete a row of `vault.old_vault_key`, and never change `vault.key_change` by hand.** Without the old key, records can be lost for ever. While it is there, nothing is lost: the vault works, and all records that are whole open.

You cannot see a content, and you do not need one. Never ask the user for a vault code.

**Which login for the SQL of this page:** the superuser of PostgreSQL, in the database `docvault`. The row-level security hides all rows from `docvault_migrate`, and it gives no error: you would see 0 rows.

## 1. What the log says

Look for `security_alarm` with `failureCode` `key_change_stopped`. It comes once for each unlock. Then look for the line `key_change_stopped`. It stands directly before the alarm, or later when the change was already older than 24 hours.

- **There is a line `key_change_stopped`.** The change has stopped. Its `failureCode` is the reason: section 2.
- **There is no such line before the alarm, and none after it until the next unlock.** The change is older than 24 hours and did not stop in the last 24 hours: section 3.

The service tries again when the vault opens. An unlock of a vault that is still open on another device starts nothing. So after a repair, the user takes **"Lock everywhere"** and then opens the vault again. Nothing else is needed.

## 2. The reasons

| `failureCode` | What it means | What to do |
|---|---|---|
| `vault_content_damaged` | The names of the vault do not open | Is there a line `record_format_unknown` with `recordType` `vault` at this time? Then do the row `unknown_format`. Else the user writes the name and the persons of the vault again **while the vault is still open**: a closed vault does not open with this damage. Then "Lock everywhere" and a new unlock. Is it closed already? The next unlock gives `method_list_damaged`: [R06](R06-leak-alarm-breach.md), section 2 |
| `method_list_damaged` | The key in the memory of the service or the list of the unlock methods is wrong. The vault was closed | The next unlock tests it again. If the alarm `method_list_damaged` comes there: [R06](R06-leak-alarm-breach.md), section 2 |
| `too_many_bad_rows` | Too many data keys do not open with any key | Section 4 |
| `unknown_format` | A newer version of the service wrote a row, or somebody changed it | Is an older version running than last week? Then go back to the newer one ([release.md](release.md)). Else section 4, with the rows of the lines `record_format_unknown` |
| `old_key_differs` | The stored old vault key is not the one that the service has in memory | Somebody wrote to the database, or it is an own fault. Make a backup now. Then [R06](R06-leak-alarm-breach.md), section 4 |
| `too_many_old_rows` | More than 500 data keys do not have the new epoch, also after a second try | Section 5 |
| `rows_left`, `not_as_written` | A fault in our code | Make a backup now. Report it with all lines `key_change_...` of this time |

## 3. Older than 24 hours, and no stop in this time

The change goes on only while the vault is open.

1. Look for lines `key_change_step_ended`. They have the number of rows and the time. If they come, it works. Ask the user to leave the vault open for some minutes.
2. Look for lines `key_change_step_failed`. The fault is in `errorClass`, `sqlState` or in the line before. Repair this first. The service tries again by itself, at the latest after 1 minute.
3. No line at all while the vault is open: look if the line `instance_lock_lost` is there ([part 01, section 11.4](../spec/01-keys-and-sessions.md)). Else report it as a fault.

## 4. Data keys that do not open

Each such row has one line `security_alarm` with `old_row_unreadable`, a `dataKeyId` and a `recordType`. After 500 lines in one run, each step has only one more line with the `count` of its others, without an ID.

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

   The answer must be `UPDATE 1`. With `UPDATE 0`, the login or the ID is wrong, and nothing has changed.
6. The user takes "Lock everywhere" and opens the vault again. The service tests the row again and brings the change to its end.

If no backup has a good row, this record is lost. The service then ends the change only when max 3 rows are bad, with max one of each `recordType`, and when it gave at least one other row the new key. Rows that an earlier change has lost do not count. If more are bad, the change stays stopped. This is a decision for the owner of the system together with the user: the user can delete the documents that do not open. After this, the change can end.

## 5. More than 500 data keys without the new epoch

The last step of a change takes max 500 rows. Our own service leaves max 3 bad rows for each change, so this number comes from a person who wrote to the database, or from a fault in our code. Nothing is lost: the old vault key stays, and the vault works. But each new unlock stops in the same way.

1. **Make a backup now**, and keep the older ones.
2. Count the rows by their epoch. `<dataKeyId>` is one of a line `old_row_unreadable`:

   ```sql
   SELECT k.epoch, count(*), o.old_epoch, o.new_epoch
     FROM vault.data_key k LEFT JOIN vault.old_vault_key o ON o.vault_id = k.vault_id
    WHERE k.vault_id = (SELECT vault_id FROM vault.data_key WHERE id = '<dataKeyId>')
    GROUP BY k.epoch, o.old_epoch, o.new_epoch ORDER BY k.epoch;
   ```
3. Are 500 rows or less outside of `new_epoch`? Then it is a fault in our code. Report it with all lines `key_change_...` of this time.
4. Are there more? Find out who wrote to the database: [R06](R06-leak-alarm-breach.md), section 4. Then repair the rows with section 4 of this page. The log names max 500 rows in a run, and after a repair the next run names the next ones.
5. Rows without a good one in a backup are lost. The user deletes these documents and years, until max 500 rows are left. Never delete a row of `vault.data_key` by hand: it can be one that the old vault key still opens.
6. The user takes "Lock everywhere" and opens the vault again. Now the service can judge the rows that are left, by the rules at the end of section 4.
