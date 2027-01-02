---
headline: A check looks at a restored app before people come back
upgrade: none
refs: artyomsv/scrivener#328
---
- `deploy/ops/restore-check.sh` compares rows and files, and it finds sessions, deleted records that are back and vaults that nobody can open. It only reads. After a good check it writes the date and the duration of the restore into the status file. The runbook R03, section 9 has the step.
- `restore.sh lists` asks when the old database answered before and is gone now. Before, a false entry of both delete lists could be taken without a word.
