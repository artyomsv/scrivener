# R02: Backup failed or old

Checked: 31 December 2026. Rules: [part 09, section 20.2](../spec/09-build-deploy-operate.md#202-steps-of-the-job). **Nobody has tried this page on a running stack yet.** So far it has only the code `too_many_gone`. The other codes come with artyomsv/scrivener#327.

This page is public. Never write a name, a host or an incident here.

## 1. The job ends with `too_many_gone`

More than 20% **and** more than 10 of the objects in the copy are gone on the live side (L84, L85). The job has moved and deleted nothing. The new dumps and the new objects are already in the backup place.

> **Do not delete anything, and do not raise the limit.** The copy can be the last good one.

There is no alarm with a message yet (artyomsv/scrivener#641): the sign is the exit code of the run, and that `daily_run` in `ops/backup-status.json` gets old. No old dump goes until a run ends well again, so copies can stay longer than 35 days (NFR-55).

> **Look at once. The stop does not wait for you.** The stopped run has copied the new objects, so the next run counts a larger copy. When the objects that are gone are then 20% or less of it, or 10 or fewer, the run ends well: they move to `removed/<date>/`, the sign goes away, and after 33 days they are deleted. In a cluster this can happen within minutes, because a failed daily run starts again up to two times. Then only the failed run and its log show it.

If you cannot explain the loss at once, stop the job first. In a cluster, set `suspend: true` at the CronJobs `backup` and `backup-request`, and delete a job of them that still runs or waits. On the local stack the job runs only when somebody starts it. While it is stopped there is no new dump, so do not leave it like this. Take `suspend` away at the end of section 2 or 3.

1. Read the line `objects <n> gone <m>` of the run: `m` of the `n` objects of the copy are gone. Compare it with the runs of the last days. If a later run has ended well by itself, the objects are in `removed/<date>/` with the date of that run. Do the next steps all the same.
2. Look at the names of the buckets in the settings of the job, `DOCVAULT_S3_BUCKET_VAULT` and `DOCVAULT_S3_BUCKET_CORPUS`. Are they those of the service? If not, correct them and start the job again.
3. Look at the live buckets. Is one empty, or is `installation.json` missing in `vault`? Does the log of the service have `storage_away` with `wrong_bucket`, or `object_garbage_stopped` with `storage_empty`? Then files are lost or in another bucket: do section 2.
4. Find out who deleted. An account that was deleted, or many documents at once, is normal. Ask the user if you can, without the name of a document. The access log has the times of the deletions.
5. If nobody can explain the number, treat it as an attack: section 2, and [R06](R06-leak-alarm-breach.md).

## 2. The objects should still be there

1. Stop the service, so that nothing more is deleted. Stop the backup job too (section 1).
2. Repair the cause: the name of the bucket, the key, or the storage.
3. Copy the missing objects from `current/` of the backup place back into the live bucket, with the same key and without the first folder: `current/vault/o/<name>` becomes `o/<name>` in the bucket `vault`. If a later run has moved them, take them from `removed/<date>/vault/o/<name>`. Replace no object that is there. If whole buckets are lost, do the restore instead (part 09, section 21).
4. Start the service, then the job. It must end well, and `gone` must be 10 or less, or a number that you can explain.

## 3. The deletions are right

If a later run has ended well by itself, the objects have moved already, and there is nothing to do. Else there is no tool for this yet (artyomsv/scrivener#327). With a client for S3 and the key of the backup job:

1. Make the list of the names that are below `current/` and not in the live buckets. Its length must be the number `gone`.
2. Move exactly these objects from `current/` to `removed/<date>/`, with the date of today in UTC as `yyyy-mm-dd` and the rest of the name unchanged. Never delete them: they go by their age.
3. Start the job again. It must end well, with `gone` 0 or a small number.

## 4. What this limit does not show

10 objects or fewer in one run never stop the job, also when they are all objects of the copy. So look at the line `objects <n> gone <m>` of the runs from time to time, or at `count` in `ops/backup-status.json`. The operator page will show this number later. A number that falls without a reason needs steps 2 to 5 of section 1. The objects lie in `removed/<date>/` until this folder is older than 33 days.
