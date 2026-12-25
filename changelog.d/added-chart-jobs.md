---
headline: The Helm chart makes the daily backup and deletes old lines of the access log
upgrade: config
refs: artyomsv/scrivener#384
---
- New required values: `opsTools.image`, `storage` with the live S3 storage, `backup` with the backup place,
  and seven names of Secrets. The file `examples/production.yaml` in the chart shows each of them.
- The backup runs at 01:30 UTC, and one more job looks twice an hour for a request of the app. Never two
  backups run at the same time.
- The file `ops/backup-status.json` has the new entry `daily_run`, so a failed daily run can be seen.
