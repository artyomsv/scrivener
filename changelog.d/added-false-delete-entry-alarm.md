---
headline: An alarm for a false entry of the delete list
upgrade: none
refs: artyomsv/scrivener#324
---
- Once a day the service looks for entries of the delete list whose record still lives. After a restore such an
  entry would delete the record. The service deletes nothing by itself: it writes `security_alarm` with
  `false_delete_entry` and the name of the file. What to do is in the runbook R05, section 9.
- A file that nobody can read hides no other one. The log has `delete_list_not_checked` with its name.
