---
headline: The app never deletes or writes in a wrong bucket
upgrade: migration
refs: artyomsv/scrivener#1067
---
- Run the image once with the command `migrate` before the start of this version. It adds the table
  `ops.installation` with the ID of this installation. The table does not stop the version before.
- At the first start the app writes the file `installation.json` into both buckets if they are empty. When a
  bucket or the database already holds files, the app is not ready and the log says `wrong_bucket`. Then look
  with the command `mark-storage`, and start it again with `--real` if both buckets are the right ones.
- The restore runbook has two new steps for this.
