---
headline: One job sends locked dumps of both databases to the backup place
upgrade: config
refs: artyomsv/scrivener#320
---
- The job `backup` of the local stack sends a dump of `docvault` and one of `keycloak`, locked with
  your public key. You start it by hand. It does not copy files yet, so it is no full backup.
- Run `deploy/local/init.sh` again before the next `up`: it makes the new secrets
  `db_keycloak_backup` and `s3_backup`. `deploy/local/README.md` says how to make the public key.
