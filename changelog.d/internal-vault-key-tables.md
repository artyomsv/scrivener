---
upgrade: migration
refs: artyomsv/scrivener#218
---
- Run the image once with the command `migrate` before the start of this version. It adds the tables
  `vault.unlock_method`, `vault.data_key`, `vault.old_vault_key` and `vault.key_change`. The version
  before still works after it.
- The database refuses a data key or an unlock method that belongs to an old vault key. Nothing writes
  these tables yet.
