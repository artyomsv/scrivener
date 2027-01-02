---
headline: After a restore, a replaced vault code opens nothing while the other method works
upgrade: none
refs: artyomsv/scrivener#324
---
- A restored backup brings back a vault code or a recovery key that the person had replaced. The app now
  refuses it while another method of the vault works.
- When both were replaced after the backup, both old ones work, because nothing else opens the papers. The
  access log of the person has `OLD_METHOD_USED` at each use.
- Only after a restore: the log line `after_restore_left_out` has the number of old methods. Tell their users.
  A person who has only the old one left needs the new script `permit-old-methods.sql`. All steps are in the
  runbook R05, section 8.
