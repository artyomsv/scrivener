---
upgrade: migration, format
refs: artyomsv/scrivener#263
---
- Run the image once with the command `migrate` before the start of this version. It adds the table
  `vault.stored_object`. The version before does not start after it, because it cannot delete a vault with
  files. The way back is a restore of the backup from before the update.
- A file in S3 has its first format version. The row says that a file is complete only when S3 has it and
  its data key is stored. Nothing writes files yet.
