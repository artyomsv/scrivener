---
upgrade: migration, format
refs: artyomsv/scrivener#539
---
- Run the image once with the command `migrate` before the start of this version. It adds the tables
  `vault.period`, `vault.filing` and `vault.frozen_filing`. The version before still works after it.
- The content of a period has its first format version. The year is only in this locked content. Nothing
  writes these tables yet.
