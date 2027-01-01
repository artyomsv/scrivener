---
headline: The backup job also copies the stored files and the delete list
upgrade: config
refs: artyomsv/scrivener#321
---
- After the dumps, the job `backup` copies the new objects of `vault` and `corpus`. Objects that are
  gone move to `removed/<date>/`. If too many are gone at once, it moves nothing and ends with an error.
- The delete list goes to its own bucket, `backup-control`, and never beside the dumps.
- Run `deploy/local/init.sh` again before the next `up`: it makes the new secret `s3_backup_read`, a
  key that can only read the live buckets.
