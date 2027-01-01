---
headline: Files that go while the backup works can no longer hide behind new files
upgrade: none
refs: artyomsv/scrivener#1511
---
- An extra backup run counts the stored files again just before it copies them, with the same limits. Before, files that went and came during its dumps made the next count too small, and the daily backup could go on after a loss. Each run now copies only the files that it has counted. A file that comes later is copied by the next run.
- If such a run finds too many files gone and cannot write down the stop, it copies nothing. An extra run that fails before its copy is complete takes the hash files of its own dumps away, so nobody restores them. No other backup changes.
- Your sign for a stopped backup counts once. If the backup cannot delete the stop after the move (`delete_failed`), it stays stopped, and you look and sign again.
- Runbook R02 was tried by hand on a local stack. It now has the commands to put lost files back and to see what is below `stop/`.
