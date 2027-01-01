---
upgrade: migration
refs: artyomsv/scrivener#291
---
- Run the image once with the command `migrate` before the start of this version. It adds the columns
  `stopped_at` and `lost_rows` to the table `vault.key_change`. The version before still works after it.
- A key change now comes to its end. While the vault is open, the service gives all data keys the new vault key in small batches, tests each of them, and then deletes the old vault key. A new start or a lock in the middle loses nothing.
- When too many data keys do not open, the change stops and the old vault key stays. The alarm is `key_change_stopped`, and the runbook is R11.
- The start of a key change stays behind the flag `key-change`.
