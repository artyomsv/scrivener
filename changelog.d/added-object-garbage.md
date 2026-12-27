---
headline: The log shows each day how many stored files the database does not know
upgrade: none
refs: artyomsv/scrivener#331
---
- The service only counts these files. It does not delete them.
- The log has the events `object_garbage_counted` and `object_garbage_stopped`, with numbers and a code. The
  second one means that a person must look: runbook R05 says how.
- After a restore, `after-restore.sql` is a must. Runbook R05 has the steps.
