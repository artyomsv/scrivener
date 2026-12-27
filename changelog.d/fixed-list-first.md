---
headline: A restore brings no deleted document back while its file still waits in the storage
upgrade: none
refs: artyomsv/scrivener#273
---
- The entry in the delete list now comes directly after the rows are gone, and before the file goes.
- After a way back to the version before, a deletion can stay in `LISTED` with `RUNNING`. The version
  before does not end such a task, and its later alarm for tasks older than 24 hours would show it. Its file still
  goes, and the next newer version ends the task.
