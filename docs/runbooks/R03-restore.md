# R03: Restore everything from a backup

The reasons and the rules are in [part 09, section 21](../spec/09-build-deploy-operate.md#21-restore). Here are only the steps. CI does them on the local stack with made-up data at each change (`ci/test-restore.sh`). **No person has done this page yet, and nobody has tried it in a cluster.**

This page is public. Never write a name, a host or an incident here.

**Four rules for the whole night:**

- Do the steps in this order. Nothing is lost when you stop: each step can start again, and the old data stays as it is.
- The script writes only after the word `--real`. Always start it without this word first, and read the answer.
- When something is different from this page, stop. Go to section 11. Do not guess.
- Only one person types the commands. Two restores at the same time disturb each other.

**How long:** target 8 hours. In CI the steps of the script need about six and a half minutes together with all their tests, with three small documents. With real data the two parts `database` and `objects` need most of the time, because they read the whole backup. You need about one hour for reading and looking.

**The script says nothing while it reads or copies.** This is normal, also for hours. To see if it works, open a second terminal and type `docker stats --no-stream`, twice with some minutes between: the numbers in `NET I/O` of the container with `restore` in its name must grow. They do not grow for 30 minutes? Then the storage does not answer: press Ctrl+C. `docker ps` must show no container with `restore-run` or `restore-check-run` in its name any more, else stop it with `docker stop <name>`. Look at the storage, and start the same command again.

## 1. What you need

- The file with the **offline backup key**, on a stick or in a folder outside the repository. Never copy it into the folder of the repository, never type it into a command, and never send it.
- The **AI bill of this month** in CHF, from the page of the provider. Round up. Without any AI call it is `0`.
- Paper or a text file outside the repository for notes.
- The owner, if you are not the owner. Some answers only the owner can give.

Open a terminal in the folder of the repository (on Windows: Git Bash), and copy this block. Correct only the path in the first line:

```bash
KEY=/path/to/TEST-backup-key
stack() { MSYS_NO_PATHCONV=1 docker compose -f deploy/local/compose.yml -f deploy/local/compose.restore.yml "$@"; }
restore() { stack run --rm --no-deps -T restore "$@"; }
check() { stack run --rm --no-deps -T restore-check "$@"; }
```

If you close the terminal, do this block again and go on.

## 2. Stop everything and write down the old names

1. Write down the three names of now:

   ```bash
   grep -E '^DOCVAULT_(BUCKET|POSTGRES|OLD)' deploy/local/.env
   ```

   If an older `.env` has none of these lines, add them now. Without them each command stops and names the line:

   ```text
   DOCVAULT_BUCKET_VAULT=vault
   DOCVAULT_BUCKET_CONTROL=control
   DOCVAULT_POSTGRES_VOLUME=postgres-data
   ```

2. Stop the app, the login and the databases. From now on nobody can use it. Start no backup until section 10:

   ```bash
   docker compose -f deploy/local/compose.yml --profile '*' stop
   ```

3. **The old names are those with which people last used the app.** Are there lines that begin with `DOCVAULT_OLD`? Then somebody has started a restore before. Have people used the app **with the three names of now**, so after section 10, step 3, of that restore?

   | | The old names are |
   |---|---|
   | No such lines | The three names of step 1 |
   | There are such lines, and people did **not** use it with the names of now | In the lines `DOCVAULT_OLD`. Leave these lines as they are. The three other names are those of a try that nobody finished |
   | There are such lines, and people **did** use it with the names of now | The three names without `OLD`. **Write them into the lines `DOCVAULT_OLD` in section 3.** People deleted records since then, and only this bucket knows it. With the older name these records come back. What people changed since then is lost, as with each restore |
   | You do not know it | Ask the owner. Do not go on before you know it |

4. Begin a list **"To delete at the end"** in your notes. Write down the old volume and the two old buckets (the old `vault` has the same ending as the old `control`), and each other name that is in `.env` now. Section 10 needs this list.

You do not know the old name of the bucket `control` any more? It is in your saved copy of the settings. Or it is the bucket whose `ops/backup-status.json` has the newest `endedAt` in the line `objects`. The line `restore_test` proves nothing here. Section 12 has the command.

## 3. Make new, empty places

1. Write new names into `deploy/local/.env`, with `-2` at the end. Take a number that no name in your list has: in a second try `-3`, and so on. **If you take new names later in this night, first add the names of the try that you leave to your list "To delete at the end".** Then write the two old names of section 2, step 3:

   ```text
   DOCVAULT_BUCKET_VAULT=vault-2
   DOCVAULT_BUCKET_CONTROL=control-2
   DOCVAULT_POSTGRES_VOLUME=postgres-data-2
   DOCVAULT_OLD_BUCKET_CONTROL=control
   DOCVAULT_OLD_POSTGRES_VOLUME=postgres-data
   ```

2. Start the two storages and make the empty databases and buckets:

   ```bash
   stack up --detach --wait postgres s3
   stack run --rm -T db-init </dev/null
   ```

   Good: both new buckets are in the answer with `made`.

3. Look:

   ```bash
   restore look </dev/null
   ```

| Line | Good | Else |
|---|---|---|
| `run <time> complete` | The last ones are the newest backups. You take the newest complete one, if it ended well (below) | `not_complete`: a run that did not end. Never take it. No complete run at all: section 11 |
| `database keycloak`, `database docvault` | `empty` | `not_empty`: you look at a used database. Do step 1 again |
| `bucket vault`, `bucket control` | `files 0` | Another number: this is no new bucket. Do step 1 again |
| `next database` | Go on with section 4 | |

`look` also works later. It always shows what is done and what comes next.

**`complete` says only that both databases are in this backup.** The run can have failed after that, for example with `copy_failed`. Then files can be missing. The last command of section 12 shows `endedAt`, the end of the last good backup: take the newest run that is **not** later than this time, in section 4 with `--run`. If you cannot read it, take the newest complete run. Then section 5 shows if files are missing: if so, begin again with the run before it.

## 4. The databases

1. Look. This opens both dumps and writes nothing. `0.01` stands for your AI bill:

   ```bash
   restore database --ai-cost 0.01 <"$KEY"
   ```

   Good: it shows the run, the time of both dumps, and `only looked`. **Write down the run and the time: all work after this time is lost.** To take an older backup, add `--run <time of the run>`.
2. Load:

   ```bash
   restore database --ai-cost 0.01 --real <"$KEY"
   ```

   **Did you use `--run` in step 1? Then add the same `--run <time of the run>` here too.** Else it loads the newest complete run.

   Good: `database: done`. Write down the number in `planned account deletions taken back`.

The answer is `migrate_first`? Then the backup is from an older version. Do this, and then step 2 again:

```bash
stack run --rm --no-deps -T migrate </dev/null
```

## 5. The documents

```bash
restore objects </dev/null
restore objects --real </dev/null
```

Good: `objects: done` and `missing 0`. Write down the number in `files`.

`missing o/<name>` or `wrong_size o/<name>`: this file is in no good state in the backup, and the script stops. Section 11 says what the owner decides. `damaged_here o/<name>` is no loss: section 11, `new_file_damaged`.

## 6. Mark the new buckets

1. Look. This writes nothing:

   ```bash
   stack run --rm --no-deps -T vault-service mark-storage </dev/null
   ```

2. Compare. For `vault`, `count` must be the number of section 5. For `control` it must be 0. `marker` must be `missing` for both.
3. Only then:

   ```bash
   stack run --rm --no-deps -T vault-service mark-storage --real </dev/null
   ```

   Good: the last line is `storage_marked`.

| You see | What you do |
|---|---|
| `marker` is `ours` for both | It is done already. Go on with section 7 |
| `marker` is `foreign`, and `markerBucket` is the same as `bucket` | This bucket belongs to another installation, often the old live one. Take new names (section 3) |
| `marker` is `foreign`, and `markerBucket` is **not** the same as `bucket` | The two names changed places. Correct `.env` and look again |
| `marker` is `unreadable` | Find out whose bucket it is, or take new names (section 3) |
| `otherFiles` or `other_files` | A name is wrong, or a wrong copy brought these files. Take new names (section 3) |
| `unreachable`, `access_denied` or another fault of S3 | It says nothing about the marker. Repair the storage first |

With new names the script does not stop here. The words `--replace <markerId>` and `--replace unreadable` take over a used bucket. This page never needs them, and [part 09, section 21](../spec/09-build-deploy-operate.md#21-restore) says what they can destroy.

## 7. The list of the deleted records

People deleted things after this backup. This list says which ones, so that they do not come back.

1. Start the old database, only for comparing. If it does not start, go on without it:

   ```bash
   stack up --detach --wait postgres-old
   ```

2. Look, and read each line:

   ```bash
   restore lists </dev/null
   ```

| Line | It means |
|---|---|
| `copied entries <n>`, `live entries <n>` | The entries in the backup and in the old live bucket |
| `only_live deleted/<file> <type>` | This deletion is newer than the last backup. Is it possible that somebody deleted something then? A few lines are normal. Many lines that nobody can explain: treat it as an attack, [R06](R06-leak-alarm-breach.md) |
| `account deleted/<file> …` | **This one entry deletes the whole vault of a person and the login**, with all documents. Somebody must know of this deletion |
| `last copy <time>, <n> days ago` | When the list was last copied |
| `no_task deleted/<file>` | The old database does not know this deletion any more. This alone is no fault |
| `old_database no_answer` | The old database could not be asked. A false entry in both lists is not found then. Did it answer earlier in this night? Then start it again (step 1) before you go on. **The script remembers this only after a start with `--real`** |
| `stop <code>: …` | The script does not go on. Section 11 |

3. Without a line `stop`:

   ```bash
   restore lists --real </dev/null
   stack stop postgres-old
   ```

   Good: `lists: done`. Write down the number in `entries`.

## 8. Say yes to the list

**After this yes the app deletes these records for ever.** No script does this step for you.

1. Look:

   ```bash
   stack run --rm --no-deps -T vault-service confirm-delete-list </dev/null
   ```

2. Read the lines `delete_list_seen`. In the last one, `count` must be the number of section 7. `withTarget` says how many records of each type will be deleted. An `ACCOUNT` in `withoutTarget` still deletes the login. A number that is much higher than you expect: stop, and do [R06](R06-leak-alarm-breach.md).
3. With 0 entries: do you know of a deletion in the last 40 days? Then its entry is missing. Stop, the owner decides.
4. Say yes. Take the 64 characters of `listHash` from the last line:

   ```bash
   stack run --rm --no-deps -T vault-service confirm-delete-list --real 0000000000000000000000000000000000000000000000000000000000000000 </dev/null
   ```

   `list_changed`: somebody changed the list since step 1. Find out who, and start again with step 1.

   `delete_list_refused`, here or in step 1: nothing is confirmed, and the service would not use this list. Look up the code in [R05, section 7](R05-deletion-late.md#7-after-a-restore-the-log-has-after_restore_waits). `entryId` is the name of the bad file. **Never delete an entry only to go on.**
5. The last look of the script:

   ```bash
   restore finish </dev/null
   restore finish --real </dev/null
   ```

   Good: `finish: done`.

## 9. Start the app, still without a way in, and check it

1. Start:

   ```bash
   stack up --detach --wait vault-service
   stack logs --no-log-prefix vault-service | grep after_restore
   ```

   Good: the first command ends without a fault, and the log has `after_restore_ended`. The deleted records are gone now. `after_restore_waits` in the last line: [R05, section 7](R05-deletion-late.md#7-after-a-restore-the-log-has-after_restore_waits).

   **From now on never start the parts `database`, `objects` and `lists` again.** The script refuses it too.
2. Wait two minutes, then look at the result. This writes nothing. `deletions_open` is normal in the first minutes: the app deletes the files of the deleted documents in a second round, one minute after the first.

   ```bash
   check </dev/null
   ```

| Line | It means |
|---|---|
| `rows users <n> vaults <n> uploads <n> documents <n> files <n>` | What is in the app now. Do you expect so many users and vaults? A number that is much too low: you have the backup of another installation or a very old one. Stop |
| `files there <n>, restored <m>, missing then <k>` | `<n>` can be lower than `<m>`, because the app has deleted records by the list. Never higher |
| `entries <n>, confirmed <m>` | `<n>` is often higher than `<m>`: the app writes an entry for each record that it deleted now. It can be lower too: the app removes entries that are older than 40 days |
| `old_method vault <id> refused` or `works` | An old vault code or recovery key is back. This is no fault. Section 10, step 1 |
| `stop <code>: …` | Do not open the way in. The lines before it name the faults. Section 11, the table for this step |
| `check: only looked` | Good. Go on |

3. Without a line `stop`:

   ```bash
   check --real </dev/null
   ```

   Good: `check: done`. The line `restore_test <time> seconds <n>` is the date and the duration of this restore since section 4, step 2, and it stands in the status file now. Write the number into your notes, with the time that you needed before.

## 10. Before people come back

1. Did the check show a line `old_method`? Then do [R05, section 8](R05-deletion-late.md#8-after-a-restore-an-old-vault-code-or-recovery-key-is-back), step 1 and 2: find these persons, and tell them what stands there.
2. Tell all users:
   - "All changes after <the time of section 4> are lost. Please add these documents again."
   - If your note of section 4 is not 0, or if the flag `account-deletion` is on: "Who wants to delete the account must ask again. The 7 days start again."
   - If you said yes to a code of group A in section 11: "Documents that you deleted after <the time of section 4> can be back. Please look and delete them again." This is always the time of the backup that you restored, also when newer backups exist. A yes to a code of group B brings nothing back, so do not say it then.
3. Open the way in, and look with an own login if the app opens:

   ```bash
   stack up --detach --wait
   ```

4. Start a backup, and then each day again: `docker compose -f deploy/local/compose.yml run --rm backup`. If it ends with `too_many_gone`, do [R02, section 3](R02-backup-failed.md#3-the-deletions-are-right-give-the-sign).
5. Do [R05, section 3](R05-deletion-late.md#3-after-a-restore), step 2 to 4, in the next days.
6. **Keep the old data** until all users have looked and the backup of step 4 ended well. **But not longer than 35 days after this night:** deleted documents are in it, also in the places of a try that you did not finish. Write the last day into your calendar now. Then:

   1. Take your list "To delete at the end". Write **all** its buckets into the first line, and **all** its volumes into the second one. Read each name twice before you press Enter. `storage` is the command of section 12:

      ```bash
      OLD_BUCKETS="vault control"
      OLD_VOLUMES="postgres-data"
      in_use=" backup backup-control corpus $(sed -nE 's/^DOCVAULT_(BUCKET|POSTGRES)[A-Z_]*=//p' deploy/local/.env | tr '\r\n' '  ') "
      stack rm --stop --force postgres-old
      for name in $OLD_BUCKETS; do
        if [[ $in_use == *" $name "* ]]; then echo "$name is in use and stays"; else storage purge "s3:$name" </dev/null; fi
      done
      for name in $OLD_VOLUMES; do
        if [[ $in_use == *" $name "* ]]; then echo "$name is in use and stays"; else docker volume rm "docvault_$name"; fi
      done
      ```

   2. Look if something is left:

      ```bash
      storage lsd s3: </dev/null
      docker volume ls --filter name=docvault_postgres-data
      ```

      Good: only `backup`, `backup-control`, `corpus` and the three names that are in `.env` without `OLD`. Each other one is of an older try: do step 1 again with its name.
   3. Take the two lines `DOCVAULT_OLD` out of `.env`.

## 11. The script stops

The last line has the code: `restore.sh: <code>`. Nothing is half done: after the repair start the same command again, and it goes on.

**These codes mean: something is wrong. No word goes around them.**

| Code | What to do |
|---|---|
| `config_not_valid <name>` | This word or setting is missing or has a wrong form. Look at the command and at `.env` |
| `bucket_not_new <name>` | A new name is the one of the old bucket or of the backup. Section 3, step 1 |
| `bucket_not_empty <bucket>` | A bucket with other files. Take new names (section 3) |
| `database_not_empty <name>` | This database is used already. Take a new name for the volume (section 3). Never empty it by hand: it can be the good one |
| `database_not_reached`, `backup_not_reached`, `bucket_not_reached` | `postgres` or `s3` gives no answer: `stack ps`, then `stack up --detach --wait postgres s3` |
| `database_failed`, `load_failed`, `copy_failed`, `list_failed` | A program stopped in the middle, for example because the disk is full. Look at the free space, then start the same command again. **If the disk is full: never delete an old volume, an old bucket or a backup, also not when it is large. It can be the last good data.** Make the disk larger, or delete what does not belong to this app. Images that nobody uses are safe to delete: `docker image prune` |
| `new_file_damaged` | The lines `damaged_here` name files of the **new** bucket with a wrong size. The backup has the good ones, so nothing is lost. Delete only these files, with the new name of the bucket: `storage deletefile s3:vault-2/o/<name> </dev/null` (section 12). Then start the same command again |
| `service_runs` | The app or the login still runs: `stack stop web vault-service keycloak` |
| `no_complete_run`, `run_not_complete` | Take another run of `look`. Without one there is no backup to restore: the owner decides |
| `other_run <run>` | The first part of this restore took another run. Take this one. For the other one, begin again with new names (section 3) |
| `key_not_valid` | The input is no key. Look at `KEY` in section 1 |
| `key_does_not_open <database>` | It is another key than the one of this backup. Look for the right file |
| `hash_wrong <database>`, `dump_not_read`, `dump_of_other_database`, `dumps_of_two_runs` | **Somebody or something changed this backup. Never use it.** Take another run with `--run`, and read [R06](R06-leak-alarm-breach.md), key "backup" |
| `migrate_first` | Section 4 |
| `after_restore_failed` | Look at the free space and start the same command again. If it comes again: stop, and do not start the app |
| `format_not_known` | The backup is from a newer version. Take this version of the app |
| `database_not_done`, `objects_not_done`, `not_marked`, `lists_not_done`, `list_not_confirmed` | You are too early. `restore look` says what comes next. `not_marked` is section 6, `list_not_confirmed` section 8 |
| `objects_not_done` after `objects: done` | A file of the new bucket is gone or damaged since then. `look` does not see this, so do not follow its answer. Start section 5 again: it names the file, or brings it again |
| `yes_without_question <code>` | You said yes to a question that the script did not ask this time. Is it `entries_not_of_task_<n>` or `deletions_not_listed_<n>`? Then the old database does not answer any more: start it again (section 7, step 1). If it does not start any more, do the row `old_database_gone` below first, and then leave this yes out. Is it `old_database_gone`? Then it answers again: leave this yes out. For another code look again without any `--accept`, and say yes only to what you see |
| `service_has_started` | The app ran with this database already. Nothing is left for the script. If you want to begin again: read the end of this section first |

**These codes come only from `check` (section 9), and no word goes around them.** The app runs already, and nobody but you can reach it. So you have time. First write the lines of the faults into your notes. Repair, and start `check` again.

| Code | What to do |
|---|---|
| `restore_not_finished` | You are too early, or the settings name another database. `restore look` says what comes next |
| `other_bucket <name>` | `.env` names another bucket than this restore. Correct the name, and start the app again |
| `service_not_started` | The app has not read the list. Section 9, step 1. It runs already? Then look for `after_restore_waits`: [R05, section 7](R05-deletion-late.md#7-after-a-restore-the-log-has-after_restore_waits) |
| `deletions_open` | The app still deletes, by the list or the file of a document that is gone already. Wait 10 minutes and look again. Still there: look for `deletion_run_failed` in the log, [R05](R05-deletion-late.md), sections 1 and 5. A file whose upload ran at the time of the backup can need 1 hour |
| `clock_wrong` | The clock of this computer or the one of the database is wrong. Set it right, and start the same command again |
| `status_not_read` | `storage cat s3:control-2/ops/backup-status.json </dev/null` (section 12) shows the file. Did a backup run already? It should not before section 10. If nobody knows who wrote it, [R06](R06-leak-alarm-breach.md). Keep a copy, delete the file, and start the same command again. The next backup writes its lines new |
| `status_failed` | The check was good, but the entry is not written. Look at the free space and start the same command again |
| `objects_without_row_<n>` | The lines `no_row` name files that no row knows. **They can be deleted documents.** Look again after some minutes. Still there: compare the names with the lines `o/<name>` of your notes, and look who else writes into this bucket. `another_name` is a file that this app never makes. A file `o/<name>` without a row has no key, so nobody can ever open it. When the owner agrees, delete only these files: `storage deletefile s3:vault-2/o/<name> </dev/null` |
| `sessions_there_<n>`, `unlock_checks_there_<n>` | Somebody used the app after the restore. `stack stop web`. Was it you, because you looked too early? Then log out, wait two hours and look again: the app deletes these rows by itself. If it was nobody that you know: [R06](R06-leak-alarm-breach.md) |
| `entries_not_valid_<n>` | A file in the delete list is no entry. Nothing in this night wrote it: [R05, section 9](R05-deletion-late.md#9-the-log-has-security_alarm-with-false_delete_entry-or-delete_list_not_checked), step 1, 3 and 4 |
| `deleted_there_<n>` | **A deleted record is back. Do not open the way in.** The lines `is_back` name the entries. First wait 10 minutes and look again: a deletion can have begun in this moment. Still there: look for `deletion_run_failed` in the log ([R05](R05-deletion-late.md), sections 1 and 5), repair the cause, and look again after 10 minutes. No such line: somebody added an entry after your yes, or the app did not delete. Do [R06, section 7](R06-leak-alarm-breach.md#7-compare-the-two-delete-lists), and then begin again from the start (below) |

**These codes mean: the owner decides.** Write down the code, the time and the decision. When the owner says yes, start the same command again with `--accept <code>` at the end, for each code once. This holds for `restore` and for `check`. The number in a code belongs to what you saw. If it changes, look again.

**Group A: after a yes, deleted records can be back.** All of them come from `restore lists`. Section 10, step 2 tells the users.

| Code | What a yes means |
|---|---|
| `no_live_list` | The old bucket cannot be read, or it is the wrong one: the line `live <reason>` before it says why. First try to repair it, and compare its name with your note of section 2. With a yes, **each record that was deleted after the time in this line can come back**. This is the time of the backup that you restore. Newer backups can have copied a part of the list, but nobody can see how much |
| `no_copied_list` | The copy of the list is missing. Only the old live list counts then, and it can have gaps |
| `last_copy_old`, `last_copy_unknown`, `run_old` | A deletion can be so old that it is in neither list. With a yes, such a record comes back |
| `newer_run` | A backup is newer than the last copy that the old bucket knows. Either this backup failed, or **this is not the bucket with which people last used the app**. Compare the name with section 2, step 3, and look at all buckets (section 12). A wrong name: correct both lines `DOCVAULT_OLD` in `.env`, and look again. With a yes to a wrong name, each record that was deleted in the newer bucket comes back |
| `deletions_not_listed_<n>` | The lines `note` name `<n>` records that were deleted, and no entry says so. With a yes they come back. Write the lines down. No tool deletes them alone: their owners must do it again in the app |
| `entries_changed_<n>` | The lines `changed`: these entries of the old live bucket name another record than the copy does under the same ID. **Somebody changed one of the two: do [R06, section 7](R06-leak-alarm-breach.md#7-compare-the-two-delete-lists) first.** With a yes the copied one counts, and the entries of these lines are left out. If such an entry was the right one, its record comes back |
| `entries_unclear_<n>` | The lines `unclear`: one list alone names two records under one ID, so one of them is false. The same as above. With a yes **none** of them is taken, and the record that was really deleted comes back |
| `entries_not_of_task_<n>` | The lines `other_task`: the old database names another record under this ID, or a deletion that never began. So the entry is false, or the old database was changed: do R06, section 7 first. With a yes **these entries are left out**, also when they are in both lists. If such an entry was the right one, its record comes back. The record that the old database names has no entry then: if it was deleted, it is in a line `note` |
| `entries_left_out_<n>` | The lines `not_valid`: these files are no good entries. With a yes they are left out, and their records come back |
| `old_database_gone` | The old database answered in an earlier start with `--real`, and now it does not. Only it knows which entries are false in both lists. First try to start it again (section 7, step 1). It does not start any more? Look into your notes for the lines `other_task`: these entries are false, and **with a yes they are taken and delete good records for ever.** So first delete them as in [R06, section 7](R06-leak-alarm-breach.md#7-compare-the-two-delete-lists), step 4. Keep the lines `note`: with a yes, these records come back. Only then say yes |

**Group B: a yes brings no deleted record back.**

| Code | What a yes means |
|---|---|
| `objects_missing_<n>` | These `<n>` files are lost. Their documents stay in the list of the person, but do not open. First look into an older run or another copy of the backup |
| `rows_without_object_<n>`, `objects_wrong_size_<n>` (`check`) | These files are lost or damaged. Compare the lines `no_object` with the lines `missing` and `wrong_size` of section 5. **All of them were there already:** then a yes changes nothing more. A lower number than in section 5 is normal, because the app has deleted some of these documents by the list. **A name that is new,** or a line `wrong_size` now: this file got lost or damaged since then. Find out why, and begin again from the start when the backup has the file |
| `logins_wait_<n>` (`check`) | The login of a deleted account is still there. First wait 10 minutes and look again. Still there: [R05, section 6](R05-deletion-late.md#6-the-log-has-account_login_not_deleted). With a yes the app goes on with it by itself. Who logs in with it sees only that the account closes |
| `vaults_closed_<n>` (`check`) | The lines `closed_vault <id> <reason>` name `<n>` vaults that nobody can open. The fault was in the old database already, or `no_login`: in the old Keycloak. **First look at an older run:** if the fault is not in it, begin again from the start with `--run`. With a yes, all other people can work, and the papers of these vaults stay locked. Keep this backup: do not delete the old data in section 10 before the owner has decided about these vaults |

**To begin again from the start:** do sections 2 and 3 again, with the next number for the three new names. Nothing is lost by this **as long as nobody has used the restored app.** Then the lines `DOCVAULT_OLD` stay as they are. **If the app was open to people already (section 10, step 3), the old names are other ones now:** section 2, step 3 says which. All that people did since then is lost, so the owner decides.

## 12. Look into a bucket by hand

With the command `storage` of [R02, section 6](R02-backup-failed.md#6-commands-for-a-person-on-the-local-stack):

```bash
storage lsd s3: </dev/null
storage cat s3:control/installation.json </dev/null
storage cat s3:control/ops/backup-status.json </dev/null
```

The first one shows the names of all buckets. In the second one the old live bucket has `"bucket":"control"` and another `installationId` than the one that `mark-storage` shows. In the third one, `endedAt` of `objects` is the end of the last good backup. Put the old name of your notes in the place of `control`.
