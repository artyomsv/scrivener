---
headline: Stored files that the database does not know can go, behind a flag that is off
upgrade: migration
refs: artyomsv/scrivener#331
---
- With `docvault.features.delete-object-garbage` the service deletes these files when they are older than 7 days.
  Do not turn it on before the three conditions of runbook R05, section 2, are true.
- After too many such files, or another sign of a wrong database, nothing goes until a person starts the new
  command `release-garbage`. Runbook R05 has the steps.
- When the list of the files breaks, only this round ends. After 3 days without a full count, the log gets
  `object_garbage_not_counted`.
- `after-restore.sql` stops this deletion. An existing installation starts with the same stop.
  With the flag on, the log says `not_released` each day until a person has looked and started `release-garbage`.
