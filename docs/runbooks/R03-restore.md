# R03: Restore everything from a backup

The reasons and the rules are in [part 09, section 21](../spec/09-build-deploy-operate.md#21-restore). Here are only the steps. CI does them on the local stack with made-up data at each change (`ci/test-restore.sh`). **No person has done this page yet, and nobody has tried it in a cluster.**

This page is public. Never write a name, a host or an incident here.

**Three rules for the whole night:**

- Do the steps in this order. Nothing is lost when you stop: each step can start again, and the old data stays as it is.
- The script writes only after the word `--real`. Always start it without this word first, and read the answer.
- When something is different from this page, stop. Go to section 11. Do not guess.

**How long:** target 8 hours. In CI the steps of the script need about five minutes together with all their tests, with three small documents. With real data the two parts `database` and `objects` need most of the time, because they read the whole backup. You need about one hour for reading and looking.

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
```

If you close the terminal, do this block again and go on.

## 2. Stop everything and write down the old names

1. Stop the app, the login and the databases. From now on nobody can use it. Start no backup until section 10:

   ```bash
   docker compose -f deploy/local/compose.yml --profile '*' stop
   ```

2. Write down the three old names:

   ```bash
   grep -E '^DOCVAULT_(BUCKET|POSTGRES)' deploy/local/.env
   ```

   **Is this your second try, after a restore that you did not finish?** Then these are the names of the first try, and not the old ones. The old ones are in the same file in the lines that begin with `DOCVAULT_OLD`. Leave those lines as they are.
3. If an older `.env` has none of these lines, the old names are `vault`, `control` and `postgres-data`.

You do not know the old name of the bucket `control` any more? It is in your saved copy of the settings. Or it is the bucket whose `ops/backup-status.json` has the newest `endedAt`. Section 12 has the command.

## 3. Make new, empty places

1. Write new names into `deploy/local/.env`: the old name with `-2` at the end. In a second try take `-3`, and so on. Then add the two old names. In a second try these two lines are there already:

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
| `run <time> complete` | The last ones are the newest backups. You take the newest complete one | `not_complete`: a run that did not end. Never take it. No complete run at all: section 11 |
| `database keycloak`, `database docvault` | `empty` | `not_empty`: you look at a used database. Do step 1 again |
| `bucket vault`, `bucket control` | `files 0` | Another number: this is no new bucket. Do step 1 again |
| `next database` | Go on with section 4 | |

`look` also works later. It always shows what is done and what comes next.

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

`missing o/<name>` or `wrong_size o/<name>`: this file is in no good state in the backup, and the script stops. Section 11 says what the owner decides.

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
| `old_database no_answer` | The old database could not be asked. A false entry in both lists is not found then |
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
5. The last look of the script:

   ```bash
   restore finish </dev/null
   restore finish --real </dev/null
   ```

   Good: `finish: done`.

## 9. Start the app, still without a way in

```bash
stack up --detach --wait vault-service
stack logs --no-log-prefix vault-service | grep after_restore
```

Good: the first command ends without a fault, and the log has `after_restore_ended`. The deleted records are gone now. `after_restore_waits` in the last line: [R05, section 7](R05-deletion-late.md#7-after-a-restore-the-log-has-after_restore_waits).

**From now on never start the parts `database`, `objects` and `lists` again.** The script refuses it too.

## 10. Before people come back

1. Look for old vault codes and recovery keys: [R05, section 8](R05-deletion-late.md#8-after-a-restore-an-old-vault-code-or-recovery-key-is-back), step 1. Tell these persons what step 2 there says.
2. Tell all users:
   - "All changes after <the time of section 4> are lost. Please add these documents again."
   - If your note of section 4 is not 0, or if the flag `account-deletion` is on: "Who wants to delete the account must ask again. The 7 days start again."
   - If you went on after `no_live_list`, `no_copied_list`, `deletions_not_listed_<n>`, `last_copy_old`, `last_copy_unknown` or `run_old`: "Documents that you deleted after <this time> can be back. Please look and delete them again."
3. Open the way in, and look with an own login if the app opens:

   ```bash
   stack up --detach --wait
   ```

4. Start a backup, and then each day again: `docker compose -f deploy/local/compose.yml run --rm backup`. If it ends with `too_many_gone`, do [R02, section 3](R02-backup-failed.md#3-the-deletions-are-right-give-the-sign).
5. Do [R05, section 3](R05-deletion-late.md#3-after-a-restore), step 2 to 4, in the next days.
6. **Keep the old data** until all users have looked and the backup of step 4 ended well. But not longer than 35 days: deleted documents are in it. Then delete the old volume and the two old buckets, and take the two lines `DOCVAULT_OLD` out of `.env`. Read each name twice before you press Enter:

   ```bash
   stack rm --stop postgres-old
   docker volume rm docvault_postgres-data
   storage purge s3:vault </dev/null
   storage purge s3:control </dev/null
   ```

   `storage` is the command of section 12.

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
| `database_failed`, `load_failed`, `copy_failed`, `list_failed` | A program stopped in the middle, for example because the disk is full. Look at the free space, then start the same command again |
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
| `service_has_started` | The app ran with this database already. Nothing is left for the script. If you want to begin again: new names (section 3) |

**These codes mean: the owner decides.** Write down the code, the time and the decision. When the owner says yes, start the same command again with `--accept <code>` at the end, for each code once. The number in a code belongs to what you saw. If it changes, look again.

| Code | What a yes means |
|---|---|
| `objects_missing_<n>` | These `<n>` files are lost. Their documents stay in the list of the person, but do not open. First look into an older run or another copy of the backup |
| `no_live_list` | The old bucket cannot be read, or it is the wrong one: the line `live <reason>` before it says why. First try to repair it, and compare its name with your note of section 2. With a yes, **each record that was deleted after the time in this line comes back** |
| `no_copied_list` | The copy of the list is missing. Only the old live list counts then, and it can have gaps |
| `last_copy_old`, `last_copy_unknown`, `run_old` | A deletion can be so old that it is in neither list. With a yes, such a record comes back |
| `deletions_not_listed_<n>` | The lines `note` name `<n>` records that were deleted, and no entry says so. With a yes they come back. Write the lines down. No tool deletes them alone: their owners must do it again in the app |
| `entries_changed_<n>` | The lines `changed`: the two lists name different records under one ID. **Mostly somebody changed one of them: do [R06](R06-leak-alarm-breach.md) first.** With a yes the copied one counts |
| `entries_not_of_task_<n>` | The lines `other_task`: the old database says something else. The entry can be false and would delete a good record. The same as above |
| `entries_left_out_<n>` | The lines `not_valid`: these files are no good entries. With a yes they are left out, and their records come back |

**To begin again from the start** is always safe: stop all (section 2), take the next number for the three new names, and leave the lines `DOCVAULT_OLD` as they are.

## 12. Look into a bucket by hand

With the command `storage` of [R02, section 6](R02-backup-failed.md#6-commands-for-a-person-on-the-local-stack):

```bash
storage lsd s3: </dev/null
storage cat s3:control/installation.json </dev/null
storage cat s3:control/ops/backup-status.json </dev/null
```

The first one shows the names of all buckets. In the second one the old live bucket has `"bucket":"control"` and another `installationId` than the one that `mark-storage` shows. In the third one, `endedAt` of `objects` is the end of the last good backup.
