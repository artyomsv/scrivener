---
headline: A new recovery key in the set-up saves a label or a name whose key number was changed
upgrade: none
refs: artyomsv/scrivener#1465, artyomsv/scrivener#1446
---
- Somebody with rights in the database can change the key number (epoch) of a data key. In the set-up,
  the change to a new vault key left such a row behind without an alarm, and nothing could open it
  after that. Now the row is saved, or it gives the alarm `old_row_unreadable` at once.
- The alarm `key_change_stopped` comes only once for each unlock, also when a key change that is older
  than 24 hours stops again.
- The runbook R11 says what to do when more than 500 data keys do not have the new epoch.
