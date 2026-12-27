---
upgrade: migration, format
refs: artyomsv/scrivener#449
---
- Run the image once with the command `migrate` before the start of this version. It adds the table
  `vault.value_set`. It does not stop the version before.
- The values of a document have their first format version. They name their document, so nobody can
  move them to another one in the database. Each change will keep the version before.
  Nothing writes this table yet.
