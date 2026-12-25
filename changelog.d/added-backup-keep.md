---
headline: The backup job deletes old backups and says when the last good one ended
upgrade: config
refs: artyomsv/scrivener#322
---
- The job reads each new dump back. Only then it deletes dumps that are 34 days old and moved files that
  are 33 days old, and writes `ops/backup-status.json`. With a wrong clock it deletes nothing.
- `backup.sh request` makes an extra dump when the app asked for one.
- Run `deploy/local/init.sh` again before the next `up`: it makes the new secret `s3_backup_status`, a
  key that can only write the status file.
