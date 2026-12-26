---
upgrade: migration
refs: artyomsv/scrivener#265
---
- Run the image once with the command `migrate` before the start of this version. It adds the table
  `vault.deletion_task`. The table does not stop the version before.
- The steps of a deletion of an upload or a document exist: the keys and rows, then the files with all versions,
  then the entry in the delete list. A stop in each step is finished later. Nothing starts a deletion yet.
