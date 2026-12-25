---
upgrade: migration
refs: artyomsv/scrivener#223
---
- Run the image once with the command `migrate` before the start of this version. It adds the tables
  `session.vault_session` and `session.unlock_check`. The version before still works after it.
- Both tables are empty after a crash of the database, and the backup holds no row of them. Nothing
  writes them yet.
