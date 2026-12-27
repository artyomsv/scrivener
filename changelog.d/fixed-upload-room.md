---
headline: Files of failed uploads can no longer fill the storage
upgrade: none
refs: artyomsv/scrivener#1175
---

- Before the first byte of a file, the service also counts the files of this vault that failed before. When they
  leave no room, the answer is `too_many_requests` with the time until a new try works.
- The service deletes files of failed uploads about 30 minutes after the failure, and no longer once a day.
