---
upgrade: migration
refs: artyomsv/scrivener#199, artyomsv/scrivener#200
---
- Run the image once with the command `migrate` before the start of this version. It adds the table `vault.vault`.
- Each block of SQL is one transaction with its user inside, and row-level security shows a user only the own vault.
- The app works again after a restart of PostgreSQL, without a restart of its own.
