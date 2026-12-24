---
upgrade: config
refs: artyomsv/scrivener#140, artyomsv/scrivener#141
---
- The new image `ops-tools` holds the PostgreSQL client, rclone and age for short jobs.
- The local stack prepares itself: `db-init` makes the databases, the roles and the buckets, and
  `migrate` makes the tables. Both run at each start and change nothing when all is there.
- Run `ci/build.sh` before the next start of the local stack. Without the images it does not start.
