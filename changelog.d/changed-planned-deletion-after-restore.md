---
headline: A restore takes back the planned deletion of an account
upgrade: none
refs: artyomsv/scrivener#314
---
- The person can have cancelled the deletion after the backup. So `deploy/ops/after-restore.sql` takes
  back each deletion of an account that still waits, and prints how many. A running one goes on.
- After a restore, tell the users: who still wants the deletion must ask again. Do this when the number
  is not 0, and when the flag `account-deletion` is on also at 0, because a request that came after the
  backup is lost. An update needs no work.
- The feature flag `account-deletion` stays off.
