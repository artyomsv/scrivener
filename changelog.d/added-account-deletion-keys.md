---
headline: The deletion of an account deletes all keys of the vault
upgrade: none
refs: artyomsv/scrivener#313
---
- The first steps of the deletion of an account end each session and delete all keys. After this, nobody
  can open the content of the vault. The delete list names the account directly after it.
- The feature flag `account-deletion` stays off, because the steps for the files, the rows and the login
  do not exist yet.
