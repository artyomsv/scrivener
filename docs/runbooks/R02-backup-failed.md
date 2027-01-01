# R02: Backup failed or old

Checked: 1 January 2027. Rules: [part 09, section 20.2](../spec/09-build-deploy-operate.md#202-steps-of-the-job). **Nobody has tried this page by hand yet.** CI runs its two commands on the local stack. So far the page has only the stop of the backup. The other codes come with artyomsv/scrivener#327.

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
4. Copy the missing objects from `current/` of the backup place back into the live bucket, with the same key and without the first folder: `current/vault/o/<name>` becomes `o/<name>` in the bucket `vault`. Replace no object that is there. If whole buckets are lost, do the restore instead (part 09, section 21).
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
4. It must end well. Then the stop is over, and `look` says `no stop`. In a cluster, delete the jobs `backup-look`, `backup-confirm` and `backup-now`.

| The end | What it means |
|---|---|
| `state_changed` | More or other objects are gone since you looked, or some came back. Look again. Then sign the new state |
| `too_many_gone` after the sign | More objects went after your sign. It does not cover them, so nothing has moved. Do section 1 again |
| `no_stop` | The copy is not stopped. There is nothing to sign |
| `stop_not_written` | The sign is not stored. Look at the key and the free space of the backup place, and sign again |

**A big deletion on purpose** needs this step too. You cannot sign before the deletion: first the next daily run stops, then you look and sign.

Never let a script or a timer send the sign. It is the proof that a person has looked.

## 4. The job ends with `stop_not_read` or `stop_not_written`

**First read the line `objects <n> gone <m>` in the log of this run, before you repair anything.** Is `<m>` more than 10 **and** more than 20% of `<n>`? Then too many objects are gone, and perhaps nothing has written this down. **Act on the same day:**

1. Keep the two numbers.
2. Switch the backup jobs off (section 2, step 2).
3. Repair the key or the storage as below. **Put no object back into the live buckets yet.** Else the next run can count a smaller part, go on and move the rest.
4. Start the daily run by hand (section 3, step 3). It must end with `too_many_gone` and the line `stop since <time>`. Now the stop is written down. If it ends well instead, objects can have moved: look for them in `removed/<date>/`, and find out why they were gone.
5. Do section 1.

In such a run the job has not copied the new objects, except when the mark is damaged. So they have no copy until the repair. An extra dump (`backup.sh request`) ends with the same codes, and it makes no dump then.

- **`stop_not_read`:** the job cannot read if there is a stop. So it moved and deleted nothing. The key of the backup place must be able to list, read, write and delete below `stop/`. If another file than `stop/mark` is there, find out who wrote it, then take it away. Then start the job again.
- If `look` says that **the mark is damaged**, nobody knows since when the copy is stopped. Find the reason as in section 1. Then sign as in section 3: the sign writes a good mark.
- **`too_many_gone stop_not_written`:** too many objects are gone, and the job could not write this down. Nothing remembers this stop, so a later run can go on when objects came back. Do the five steps above.

## 5. What this limit does not show

10 objects or fewer in one run never stop the job, also when they are all objects of the copy. So look at the line `objects <n> gone <m>` of the runs from time to time, or at `count` in `ops/backup-status.json`. The operator page will show this number later. A number that falls without a reason needs the steps of section 1. The objects lie in `removed/<date>/` until this folder is older than 33 days.
