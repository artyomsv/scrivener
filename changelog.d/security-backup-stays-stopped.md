---
headline: A stopped backup stays stopped until a person has looked and signed
upgrade: config
refs: artyomsv/scrivener#1451
---
- When more than 20% and more than 10 stored files are gone at once, the backup moves and deletes nothing any more, until you have looked. Before, a later run could go on by itself. New files are still copied, and each daily run ends with `too_many_gone`.
- After a big deletion on purpose, do one extra step: `backup.sh look`, then `backup.sh confirm <state>`. Runbook R02 says how. The sign covers only the files that you have seen.
- Before the update: if the key of the backup place is limited to some folders, let it also list, read, write and delete below `stop/`. Without this, each daily run ends with `stop_not_read`, and new files are not copied when too many are gone. A key for the whole place needs no change.
- Look at the settings of the backup place too: it must have no rule of its own that deletes files by age. Such a rule could delete the stop and files that are still in use.
- Do not go back to an older version during a stop: it does not know the stop.
- During a stop, old copies can stay longer than 35 days. The privacy page says so in both languages.
