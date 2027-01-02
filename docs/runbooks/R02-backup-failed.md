# R02: Backup failed or old

Checked: 1 January 2027. Rules: [part 09, section 20.2](../spec/09-build-deploy-operate.md#202-steps-of-the-job). On 1 January 2027 the steps with `look`, `confirm`, the copy back and the next daily run were tried by hand, for a loss (section 2) and for `stop_not_read` with a foreign file below `stop/` (section 4). This was a local stack with only the storages, the jobs and made-up files. **Nobody has tried this page in a cluster, with the service running, or with a key that lacks a right.** CI runs `look` and `confirm` on the local stack. Sections 1 to 6 are about the stop of the backup, and section 7 has the other codes.

This page is public. Never write a name, a host or an incident here.

## 1. The job ends with `too_many_gone`

More than 20% **and** more than 10 of the objects in the copy were gone on the live side at once (L84, L85). The job has stopped. **It stays stopped until you have looked and signed.** No restart, no new version, no setting and no waiting ends the stop, also not when files come back.

During the stop:

- The job still makes its dumps and copies new objects. Each daily run ends with `too_many_gone`.
- Nothing moves and nothing is deleted at the backup place. So copies can stay longer than 35 days (NFR-55), and the place gets larger.
- There is no alarm with a message yet (artyomsv/scrivener#641). The sign is the exit code of the run, and that `daily_run` in `ops/backup-status.json` gets old.

> **Do not delete anything by hand, also not the object `stop/mark`, and do not raise the limit.** The copy can be the last good one.

**Look first. This changes nothing:**

- Local stack: `docker compose -f deploy/local/compose.yml run --rm backup /ops/backup.sh look`
- Cluster, in the namespace of the release. The log of the job `backup-look` has the answer:

  ```bash
  kubectl create job backup-look --from=cronjob/backup --dry-run=client -o json |
    jq '.spec.template.spec.containers[0].command += ["look"]' | kubectl create -f -
  ```

| Line | Meaning |
|---|---|
| `gone vault/o/<id>` | One line for each object that is gone. The ID is random and says nothing about the document |
| `bucket vault objects <n> gone <m>` | How many objects of this bucket the copy has, and how many of them are gone. If all are gone, think of a wrong name of the bucket |
| `stop since <time>, then <m> of <n> objects were gone` | The first run that stopped |
| `now <m> of <n> objects are gone, <part>%` | The state of this moment |
| `state <64 characters>` | The code of exactly this state. You need it for the sign |
| `no stop` | The copy is not stopped |

**Then find the reason:**

1. Look at the names of the buckets in the settings of the job, `DOCVAULT_S3_BUCKET_VAULT` and `DOCVAULT_S3_BUCKET_CORPUS`. Are they those of the service? If not, do section 2.
2. Look at the live buckets. Is one empty, or is `installation.json` missing in `vault`? Does the log of the service have `storage_away` with `wrong_bucket`, or `object_garbage_stopped` with `storage_empty`? Then files are lost or in another bucket: do section 2.
3. Find out who deleted. An account that was deleted, or many documents at once, is normal. Ask the user if you can, without the name of a document. The access log has the times of the deletions. If the deletions are right, do section 3.
4. If nobody can explain the number, treat it as an attack: section 2, and [R06](R06-leak-alarm-breach.md). Sign nothing.

## 2. A loss: the objects should still be there

1. Stop the service, so that nothing more is deleted.
2. Switch the backup jobs off while you repair. In a cluster, set `suspend: true` at the CronJobs `backup` and `backup-request`, and wait until no job of them runs. On the local stack the job runs only when somebody starts it. There is no new dump in this time, so do not leave it like this.
3. Repair the cause: the name of the bucket, the key, or the storage.
4. Copy the missing objects from `current/` of the backup place back into the live bucket, with the same name and without the first folder: `current/vault/o/<name>` becomes `o/<name>` in the bucket `vault`. Take only the names of the lines `gone`, and replace no object that is there. The keys of the job cannot do this: it needs a key that can read the backup place and write into the live bucket. The commands for the local stack are in section 6. If whole buckets are lost, do the restore instead ([R03](R03-restore.md)).
5. Start the service.
6. Look again (section 1). Now 0 objects should be gone, or only some that you can explain. **The stop is still there.** Sign it as in section 3, and switch the jobs on again.

**After a wrong name of a bucket:** during the stop the job has copied the objects of the wrong bucket too. With the right name they count as gone, and `look` shows them. Compare some of these names with the wrong bucket. If they all come from there, sign. They then leave the copy in the normal way.

## 3. The deletions are right: give the sign

**After the sign the backup deletes again.** The objects that are gone move to `removed/<date>/` in the next daily run and stay there until this folder is older than 33 days. The same run deletes the dumps and the folders that got too old during the stop. If you still need an old dump, copy it to another place first.

1. Look (section 1), and read the numbers and the names. Take the code of the line `state`.
2. Sign exactly this state:
   - Local stack: `docker compose -f deploy/local/compose.yml run --rm backup /ops/backup.sh confirm <state>`
   - Cluster: the command of section 1, with the name `backup-confirm` and with `["confirm", "<state>"]` in the place of `["look"]`.
3. Start the daily run soon after it. Local stack: `docker compose -f deploy/local/compose.yml run --rm backup`. Cluster: `kubectl create job backup-now --from=cronjob/backup`.
4. It must end well. Its log still has the line `stop since <time>`, because the stop ends only with this run. Then the stop is over, and `look` says `no stop`. In a cluster, delete the jobs `backup-look`, `backup-confirm` and `backup-now`.

| The end | What it means |
|---|---|
| `state_changed` | More or other objects are gone since you looked, or some came back. Look again. Then sign the new state |
| `too_many_gone` after the sign | More objects went after your sign. It does not cover them, so nothing has moved. Do section 1 again |
| `no_stop` | The copy is not stopped. There is nothing to sign |
| `stop_not_written` | The sign is not stored. Look at the key and the free space of the backup place, and sign again |
| `delete_failed` in the daily run after the sign, and `look` still shows a stop | The signed objects have moved, but the job could not delete the mark. The sign is used up. Let the key delete below `stop/`, look again and sign again |
| `delete_failed stop_not_written` in this run | The same, but the sign is perhaps still there. Repair the key on the same day. Until then the objects of this sign could move once more without a question |

**A big deletion on purpose** needs this step too. You cannot sign before the deletion: first the next daily run stops, then you look and sign.

Never let a script or a timer send the sign. It is the proof that a person has looked.

## 4. The job ends with `stop_not_read` or `stop_not_written`

**First read the line `objects <n> gone <m>` in the log of this run, before you repair anything.** Is `<m>` more than 10 **and** more than 20% of `<n>`? Then too many objects are gone, and perhaps nothing has written this down. An extra dump writes this line twice, before and after its dumps: read the last one. **Act on the same day:**

1. Keep the two numbers.
2. Switch the backup jobs off (section 2, step 2).
3. Repair the key or the storage as below. **Put no object back into the live buckets yet.** Else the next run can count a smaller part, go on and move the rest.
4. Start the daily run by hand (section 3, step 3). It must end with `too_many_gone` and the line `stop since <time>`. Now the stop is written down. If it ends well instead, objects can have moved: look for them in `removed/<date>/`, and find out why they were gone.
5. Do section 1.

In such a run the job has not copied the new objects, except when the mark is damaged. So they have no copy until the repair. An extra dump (`backup.sh request`) ends with the same codes, and it makes no dump then. If the objects went while it sent its dumps, two dumps without a `.sha256` stay in `dumps/<run>-extra/`. This is also so after another code, when the copy of this run is not complete. They are no good backup: do not restore them. With `delete_failed docvault` or `delete_failed keycloak` in the log, a `.sha256` is still there, and this dump is no good backup either.

- **`stop_not_read`:** the job cannot read if there is a stop. So it moved and deleted nothing. The key of the backup place must be able to list, read, write and delete below `stop/`. If another file than `stop/mark` is there, find out who wrote it, then take it away. `look` does not show its name, it also ends with `stop_not_read`. So list the folder `stop/` yourself (local stack: section 6). Then start the job again.
- If `look` says that **the mark is damaged**, nobody knows since when the copy is stopped. Find the reason as in section 1. Then sign as in section 3: the sign writes a good mark.
- **`too_many_gone stop_not_written`:** too many objects are gone, and the job could not write this down. Nothing remembers this stop, so a later run can go on when objects came back. Do the five steps above.

## 5. What this limit does not show

10 objects or fewer in one run never stop the job, also when they are all objects of the copy. So look at the line `objects <n> gone <m>` of the runs from time to time, or at `count` in `ops/backup-status.json`. The operator page will show this number later. A number that falls without a reason needs the steps of section 1. The objects lie in `removed/<date>/` until this folder is older than 33 days.

## 6. Commands for a person on the local stack

They use the key `admin` of the local storage, which the job does not have. In a cluster use the tools of your storage. Start in the folder of the repository:

```bash
storage() {
  MSYS_NO_PATHCONV=1 docker compose -f deploy/local/compose.yml run --rm --no-deps -T db-init bash -euc '
    export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=SeaweedFS RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_S3_ENDPOINT
    export RCLONE_CONFIG_S3_ACCESS_KEY_ID=admin RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_admin)
    exec rclone --s3-no-check-bucket "$@"' rclone "$@"
}
```

- What is below `stop/`: `storage lsf s3:backup/stop/ </dev/null`
- Take away a file that is not `mark`: `storage deletefile s3:backup/stop/<name> </dev/null`
- Put the missing objects of `vault` back (section 2, step 4). For `corpus`, write `corpus` in each place of `vault`:

  ```bash
  docker compose -f deploy/local/compose.yml run --rm -T backup /ops/backup.sh look </dev/null |
    tr -d '\r' | sed -n 's|^gone vault/||p' >missing
  [ -s missing ] && storage copy --ignore-existing --files-from-raw - s3:backup/current/vault/ s3:vault/ <missing
  rm missing
  ```

## 7. The other codes

The last line of the log is `backup.sh: <code>`. The run stopped there, and it deleted nothing that the code does not name. `ops/backup-status.json` stays as it was. **The last good backup stays at its place.** Repair the cause, then start the job again. Two days without a good run are a real danger: act on the same day.

The line before it can have the code of the stream, and it says more: `dump_failed` (the database), `encrypt_failed` (the public key), `upload_failed` (the backup place) or `hash_failed`.

| Code | What to do |
|---|---|
| `config_not_valid <name>` | This setting or this file with a secret is missing or has a wrong form |
| `docvault_failed`, `keycloak_failed` | There is no good dump of this database. Look at the code before it. With `dump_failed`: does PostgreSQL run, and can the role `docvault_backup` or `keycloak_backup` log in? With `upload_failed`: does the backup place answer, is its disk full, can the key write? |
| `list_failed` | A list of a bucket broke. Does the live storage and the backup place answer, and can the keys list? |
| `copy_failed <bucket>` | The new objects of this bucket are not all copied. Look at the free space and the key. The next run copies the rest. Until then do not use the dumps of this run for a restore, if you have an older one |
| `move_failed`, `delete_failed` | The key cannot write or delete at the backup place. Old backups stay longer than they may (NFR-55) |
| `read_back_failed <database>` | The dump at the backup place is not the one that was sent. **Do not trust this place before you know why.** Start the job again. If it comes again, take another place |
| `clock_wrong` | The clock of the job and the one of the backup place are more than one hour apart. Set the clock right. Nothing was deleted by age |
| `name_not_known` | At the backup place is a file that the job does not know. Find out who wrote it, then take it away. Nothing was deleted by age |
| `status_failed` | The backup is good, but the job could not write its time. Look at the bucket `control` and the key for `ops/` |
| `request_not_valid` | `ops/backup-request.json` in `control` has a wrong form. Only the app writes it: find out who changed it |

It is good when a run ends with the exit code 0, and `daily_run` in `ops/backup-status.json` is from today.
