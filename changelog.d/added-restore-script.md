---
headline: One script and one runbook restore the whole app from a backup
upgrade: config
refs: artyomsv/scrivener#327
---
- `deploy/ops/restore.sh` restores the databases, the documents and the list of the deleted records in parts. It refuses dumps of two runs, changed dumps and places with data, and it stops when a deleted record could come back. The runbook R03 has the steps.
- The names of the buckets and of the database volume of the local stack are now in `deploy/local/.env`. An operator of a local stack that exists adds three lines to this file before the next start:
  `DOCVAULT_BUCKET_VAULT=vault`, `DOCVAULT_BUCKET_CONTROL=control` and `DOCVAULT_POSTGRES_VOLUME=postgres-data`. Without them Compose stops and names the line that is missing. A new stack has them from `deploy/local/init.sh`.
