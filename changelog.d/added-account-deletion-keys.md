---
headline: The deletion of an account deletes all keys of the vault
upgrade: migration
refs: artyomsv/scrivener#313
---
- The first steps of the deletion of an account end each session and delete all keys. After this, nobody
  can open the content of the vault. The delete list names the account directly after it.
- The migration runs at the start of the service. From then on the database refuses a new key for an account
  that is being deleted. An operator does nothing.
- The feature flag `account-deletion` stays off, because the steps for the files, the rows and the login
  do not exist yet.
