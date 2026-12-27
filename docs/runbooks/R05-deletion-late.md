# R05: Deletion late

Rules: [part 02, section 12.3](../spec/02-data-model.md) and [part 09, section 13](../spec/09-build-deploy-operate.md). **Nobody has tried this page on a running stack yet.** The alarm "Deletion late" and the account deletion without a login come with artyomsv/scrivener#638.

> **Never delete a row or a file by hand** to make a line of the log go away. A row without its file is only untidy. A file without its row is found only by a list of the whole bucket.

## 1. The log has `object_purge_failed`

The daily work could not delete some old files. `count` is the number of faults, `failureCode` is the first one. Nothing is lost: the rows stay, and the service tries again after 1 hour. The next good round does all of it.

| `failureCode` | What to do |
|---|---|
| `unreachable` | Look if S3 runs and if the service reaches it. One line alone needs nothing |
| `tls` | Look at the certificate of S3 and at `docvault.storage.ca` |
| `access_denied` | The key of the service needs the rights to list and to delete, also old versions, in both buckets |
| `no_such_bucket`, `region_mismatch`, `address_refused` | Look at the settings `docvault.storage.*` |
| `wrong_bucket` | The marker of the bucket is missing or is not ours. **First look at the names of the buckets.** Use `mark-storage` only as part 02, section 12.4 says |
| `other` | Look at the log of S3 at this time |
| no code | A fault of the service or of the database. Look at the lines before this one |

It is good again when 1 hour passed without a new line. `object_purge_ended` comes only when a file was deleted.

If the line comes for more than 24 hours, deleted files are still in the storage. Tell the owner of the system: the time limit for deletions (NFR-55) runs.

## 2. The start stops with `upload_limit_not_valid`

`docvault.upload.unfinished` is shorter than 1 hour. The daily work deletes a write that is older than this time, so a shorter time could delete an upload that still runs.

Set it to 1 hour or more, or remove it: the default is 1 hour. Then start the service again.
