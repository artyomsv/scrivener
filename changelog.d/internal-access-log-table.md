---
upgrade: migration
refs: artyomsv/scrivener#220
---
- Run the image once with the command `migrate` before the start of this version. It adds the table
  `audit.access_log`. The version before still works after it.
- The app can only add lines to the access log and read them. The database sets the time and
  the number. Only the clean-up role can delete a line, and only after 12 months. Nothing writes a line yet.
